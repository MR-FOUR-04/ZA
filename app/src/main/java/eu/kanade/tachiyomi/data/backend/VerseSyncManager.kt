package eu.kanade.tachiyomi.data.backend

import eu.kanade.tachiyomi.animesource.model.SAnime
import eu.kanade.tachiyomi.source.model.SManga
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import tachiyomi.domain.backend.model.SyncLibraryEntry
import tachiyomi.domain.backend.model.SyncProgress
import tachiyomi.domain.backend.model.SyncPushRequest
import tachiyomi.domain.backend.model.VerseSyncLogic
import tachiyomi.domain.entries.anime.model.Anime
import tachiyomi.domain.entries.anime.model.AnimeUpdate
import tachiyomi.domain.entries.anime.repository.AnimeRepository
import tachiyomi.domain.entries.manga.model.Manga
import tachiyomi.domain.entries.manga.model.MangaUpdate
import tachiyomi.domain.entries.manga.repository.MangaRepository
import tachiyomi.domain.history.anime.repository.AnimeHistoryRepository
import tachiyomi.domain.history.manga.repository.MangaHistoryRepository
import tachiyomi.domain.items.chapter.model.ChapterUpdate
import tachiyomi.domain.items.chapter.repository.ChapterRepository
import tachiyomi.domain.items.episode.model.EpisodeUpdate
import tachiyomi.domain.items.episode.repository.EpisodeRepository
import kotlin.math.abs

sealed interface VerseSyncState {
    data object Idle : VerseSyncState
    data object Syncing : VerseSyncState
    data class Synced(val atMs: Long) : VerseSyncState
    data object Failed : VerseSyncState
}

/**
 * Library sync engine for the Verse backend.
 *
 * Model: snapshot-diff. The last synced snapshot (per entry key) is kept
 * locally; the current library (favorites + reading/watching progress) is
 * snapshotted, diffed against it, and changes are pushed in batches.
 * Pulls apply server entries with last-write-wins by updatedAt. Sync runs
 * on sign-in, on app foreground, and debounced after library changes; it
 * never blocks reading or watching, and failures retry silently with
 * backoff.
 */
class VerseSyncManager(
    private val config: VerseBackendConfig,
    private val api: VerseBackendApi,
    private val authManager: VerseAuthManager,
    private val localStore: VerseLocalSocialStore,
    private val mangaRepository: MangaRepository,
    private val animeRepository: AnimeRepository,
    private val chapterRepository: ChapterRepository,
    private val episodeRepository: EpisodeRepository,
    private val mangaHistoryRepository: MangaHistoryRepository,
    private val animeHistoryRepository: AnimeHistoryRepository,
) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val syncMutex = Mutex()

    private val _state = MutableStateFlow<VerseSyncState>(VerseSyncState.Idle)
    val state: StateFlow<VerseSyncState> = _state.asStateFlow()

    private var retryJob: Job? = null
    private var observersStarted = false

    /** Starts library-change observers once; safe to call repeatedly. */
    fun start() {
        if (observersStarted || !config.isConfigured) return
        observersStarted = true
        mangaRepository.getLibraryMangaAsFlow()
            .debounce(LIBRARY_DEBOUNCE_MS)
            .onEach { if (authManager.isSignedIn) syncNow() }
            .launchIn(scope)
        animeRepository.getLibraryAnimeAsFlow()
            .debounce(LIBRARY_DEBOUNCE_MS)
            .onEach { if (authManager.isSignedIn) syncNow() }
            .launchIn(scope)
    }

    /** App moved to foreground: pull + push when signed in. */
    fun onForeground() {
        if (config.isConfigured && authManager.isSignedIn) {
            syncNow()
        }
    }

    /** Initial merge after sign-in: pull server state, then push local winners. */
    fun onSignedIn() {
        start()
        syncNow()
    }

    fun onSignedOut() {
        retryJob?.cancel()
        _state.value = VerseSyncState.Idle
    }

    fun syncNow() {
        if (!config.isConfigured || !authManager.isSignedIn) return
        scope.launch { syncWithRetry() }
    }

    private suspend fun syncWithRetry() {
        syncMutex.withLock {
            _state.value = VerseSyncState.Syncing
            var attempt = 0
            while (true) {
                try {
                    syncOnce()
                    _state.value = VerseSyncState.Synced(System.currentTimeMillis())
                    return
                } catch (_: Exception) {
                    if (!authManager.isSignedIn) {
                        _state.value = VerseSyncState.Idle
                        return
                    }
                    _state.value = VerseSyncState.Failed
                    if (attempt >= MAX_INLINE_ATTEMPTS) {
                        scheduleRetry(attempt)
                        return
                    }
                    delay(VerseSyncLogic.backoffMs(attempt))
                    attempt++
                }
            }
        }
    }

    private fun scheduleRetry(attempt: Int) {
        retryJob?.cancel()
        retryJob = scope.launch {
            delay(VerseSyncLogic.backoffMs(attempt))
            if (authManager.isSignedIn) syncNow()
        }
    }

    private suspend fun syncOnce() {
        val snapshot = localStore.loadSnapshot()
        val known = snapshot.entries.associateBy { it.key }.toMutableMap()
        var cursor = snapshot.cursor

        // Pull every page of deltas, applying server winners locally.
        while (true) {
            val pull = api.pullLibrary(cursor)
            if (pull.entries.isEmpty()) {
                cursor = pull.cursor
                break
            }
            for (serverEntry in pull.entries) {
                val localUpdatedAt = localUpdatedAtFor(serverEntry)
                if (VerseSyncLogic.incomingWins(serverEntry.updatedAt, localUpdatedAt)) {
                    applyServerEntry(serverEntry)
                }
                val current = known[serverEntry.key]
                if (VerseSyncLogic.incomingWins(serverEntry.updatedAt, current?.updatedAt)) {
                    known[serverEntry.key] = serverEntry
                }
            }
            if (pull.cursor == cursor) break
            cursor = pull.cursor
            if (pull.entries.size < PULL_PAGE_SIZE) break
        }

        // Push local changes relative to the merged known state. Existing
        // entries only push when the local change is genuinely newer than
        // the known server state (LWW); an older or incomplete local state
        // never overwrites a newer server entry.
        val local = buildLocalSnapshot()
        val now = System.currentTimeMillis()
        val toPush = mutableListOf<SyncLibraryEntry>()
        for ((key, localEntry) in local) {
            val entry = localEntry.entry
            val before = known[key]
            if (before == null) {
                toPush += entry.copy(
                    updatedAt = VerseSyncLogic.nextUpdatedAt(null, maxOf(now, entry.updatedAt)),
                )
                continue
            }
            if (VerseSyncLogic.samePayload(before, entry)) continue
            if (entry.updatedAt <= before.updatedAt) continue
            // Chapters/episodes not fetched yet: local progress is unknown,
            // not zero. Keep the server progress until items exist locally.
            if (localEntry.itemCount == 0 && before.progress.number > 0) continue
            // Furthest-progress model: never regress progress or completion.
            if (entry.progress.number < before.progress.number) continue
            if (before.status == SyncLibraryEntry.STATUS_COMPLETED &&
                entry.status != SyncLibraryEntry.STATUS_COMPLETED &&
                entry.progress.number <= before.progress.number
            ) {
                continue
            }
            toPush += entry.copy(
                updatedAt = VerseSyncLogic.nextUpdatedAt(before.updatedAt, entry.updatedAt),
            )
        }
        for ((key, before) in known) {
            if (key !in local && !before.deleted) {
                toPush += before.copy(
                    deleted = true,
                    updatedAt = VerseSyncLogic.nextUpdatedAt(before.updatedAt, now),
                )
            }
        }
        for (chunk in VerseSyncLogic.chunkForPush(toPush)) {
            api.pushLibrary(SyncPushRequest(entries = chunk))
        }

        val merged = VerseSyncLogic.merge(known, toPush)
        localStore.saveSnapshot(
            VerseSyncSnapshot(cursor = cursor, entries = merged.values.toList()),
        )
    }

    // region Local snapshot

    /** A local snapshot entry plus how many chapters/episodes exist locally. */
    private data class LocalSnapshotEntry(
        val entry: SyncLibraryEntry,
        val itemCount: Int,
    )

    private suspend fun buildLocalSnapshot(): Map<String, LocalSnapshotEntry> {
        val entries = mutableMapOf<String, LocalSnapshotEntry>()
        for (manga in mangaRepository.getMangaFavorites()) {
            val entry = mangaEntry(manga)
            entries[entry.entry.key] = entry
        }
        for (anime in animeRepository.getAnimeFavorites()) {
            val entry = animeEntry(anime)
            entries[entry.entry.key] = entry
        }
        return entries
    }

    private suspend fun mangaEntry(manga: Manga): LocalSnapshotEntry {
        val chapters = chapterRepository.getChapterByMangaId(manga.id)
        val history = mangaHistoryRepository.getHistoryByMangaId(manga.id)
        val latestHistory = history.maxByOrNull { it.readAt?.time ?: 0L }
        val latestChapter = latestHistory?.let { h -> chapters.firstOrNull { it.id == h.chapterId } }
        // Furthest-progress model: progress is the highest chapter reached,
        // so re-reading an older chapter never moves sync progress backwards.
        val historyNumber = latestChapter?.chapterNumber?.takeIf { it >= 0 } ?: 0.0
        val maxReadNumber = chapters.filter { it.read }
            .maxOfOrNull { it.chapterNumber }?.takeIf { it >= 0 } ?: 0.0
        val progressNumber = maxOf(historyNumber, maxReadNumber)
        val progressChapter = chapters.firstOrNull {
            it.isRecognizedNumber && abs(it.chapterNumber - progressNumber) < NUMBER_EPSILON
        }
        val position = progressChapter?.lastPageRead?.toDouble()
            ?: latestChapter?.lastPageRead?.toDouble()
            ?: 0.0
        val completed = chapters.isNotEmpty() &&
            chapters.all { it.read } &&
            manga.status == SManga.COMPLETED.toLong()
        val updatedAt = listOf(
            epochMs(manga.favoriteModifiedAt ?: 0L),
            epochMs(manga.dateAdded),
            epochMs(manga.lastModifiedAt),
            chapters.maxOfOrNull { epochMs(it.lastModifiedAt) } ?: 0L,
            latestHistory?.readAt?.time ?: 0L,
        ).max()
        return LocalSnapshotEntry(
            entry = SyncLibraryEntry(
                sourceId = manga.source.toString(),
                url = manga.url,
                title = manga.title,
                type = SyncLibraryEntry.TYPE_MANGA,
                status = if (completed) {
                    SyncLibraryEntry.STATUS_COMPLETED
                } else {
                    SyncLibraryEntry.STATUS_READING
                },
                progress = SyncProgress(number = progressNumber, position = position),
                anilistId = manga.anilistId,
                deleted = false,
                updatedAt = updatedAt,
            ),
            itemCount = chapters.size,
        )
    }

    private suspend fun animeEntry(anime: Anime): LocalSnapshotEntry {
        val episodes = episodeRepository.getEpisodeByAnimeId(anime.id)
        val history = animeHistoryRepository.getHistoryByAnimeId(anime.id)
        val latestHistory = history.maxByOrNull { it.seenAt?.time ?: 0L }
        val latestEpisode = latestHistory?.let { h -> episodes.firstOrNull { it.id == h.episodeId } }
        val historyNumber = latestEpisode?.episodeNumber?.takeIf { it >= 0 } ?: 0.0
        val maxSeenNumber = episodes.filter { it.seen }
            .maxOfOrNull { it.episodeNumber }?.takeIf { it >= 0 } ?: 0.0
        val progressNumber = maxOf(historyNumber, maxSeenNumber)
        val progressEpisode = episodes.firstOrNull {
            it.isRecognizedNumber && abs(it.episodeNumber - progressNumber) < NUMBER_EPSILON
        }
        val position = progressEpisode?.lastSecondSeen?.toDouble()
            ?: latestEpisode?.lastSecondSeen?.toDouble()
            ?: 0.0
        val completed = episodes.isNotEmpty() &&
            episodes.all { it.seen } &&
            anime.status == SAnime.COMPLETED.toLong()
        val updatedAt = listOf(
            epochMs(anime.favoriteModifiedAt ?: 0L),
            epochMs(anime.dateAdded),
            epochMs(anime.lastModifiedAt),
            episodes.maxOfOrNull { epochMs(it.lastModifiedAt) } ?: 0L,
            latestHistory?.seenAt?.time ?: 0L,
        ).max()
        return LocalSnapshotEntry(
            entry = SyncLibraryEntry(
                sourceId = anime.source.toString(),
                url = anime.url,
                title = anime.title,
                type = SyncLibraryEntry.TYPE_ANIME,
                status = if (completed) {
                    SyncLibraryEntry.STATUS_COMPLETED
                } else {
                    SyncLibraryEntry.STATUS_WATCHING
                },
                progress = SyncProgress(number = progressNumber, position = position),
                anilistId = anime.anilistId,
                deleted = false,
                updatedAt = updatedAt,
            ),
            itemCount = episodes.size,
        )
    }

    /**
     * DB trigger timestamps (favorite_modified_at, last_modified_at) are
     * epoch seconds while history/dateAdded are epoch millis; normalize
     * everything to millis so LWW comparisons are meaningful.
     */
    private fun epochMs(value: Long): Long {
        return if (value in 1 until SECONDS_THRESHOLD) value * 1000 else value
    }

    private suspend fun localUpdatedAtFor(serverEntry: SyncLibraryEntry): Long? {
        val sourceId = serverEntry.sourceId.toLongOrNull() ?: return null
        return if (serverEntry.isAnime) {
            animeRepository.getAnimeByUrlAndSourceId(serverEntry.url, sourceId)
                ?.let { animeEntry(it).entry.updatedAt }
        } else {
            mangaRepository.getMangaByUrlAndSourceId(serverEntry.url, sourceId)
                ?.let { mangaEntry(it).entry.updatedAt }
        }
    }

    // endregion

    // region Applying server entries

    private suspend fun applyServerEntry(entry: SyncLibraryEntry) {
        val sourceId = entry.sourceId.toLongOrNull() ?: return
        if (entry.isAnime) {
            applyAnimeEntry(entry, sourceId)
        } else {
            applyMangaEntry(entry, sourceId)
        }
    }

    private suspend fun applyMangaEntry(entry: SyncLibraryEntry, sourceId: Long) {
        val local = mangaRepository.getMangaByUrlAndSourceId(entry.url, sourceId)
        if (entry.deleted) {
            if (local?.favorite == true) {
                mangaRepository.updateManga(
                    MangaUpdate(id = local.id, favorite = false, dateAdded = 0),
                )
            }
            return
        }
        val mangaId = if (local == null) {
            mangaRepository.insertManga(
                Manga.create().copy(
                    source = sourceId,
                    url = entry.url,
                    title = entry.title,
                    favorite = true,
                    dateAdded = entry.updatedAt,
                    anilistId = entry.anilistId,
                ),
            ) ?: return
        } else {
            mangaRepository.updateManga(
                MangaUpdate(
                    id = local.id,
                    favorite = true,
                    dateAdded = if (local.favorite) local.dateAdded else entry.updatedAt,
                    anilistId = entry.anilistId ?: local.anilistId,
                ),
            )
            local.id
        }
        applyMangaProgress(mangaId, entry)
    }

    private suspend fun applyMangaProgress(mangaId: Long, entry: SyncLibraryEntry) {
        if (entry.progress.number <= 0) return
        val chapters = chapterRepository.getChapterByMangaId(mangaId)
        if (chapters.isEmpty()) return
        val updates = chapters.mapNotNull { chapter ->
            if (!chapter.isRecognizedNumber) return@mapNotNull null
            val isTarget = abs(chapter.chapterNumber - entry.progress.number) < NUMBER_EPSILON
            val shouldRead = chapter.chapterNumber <= entry.progress.number + NUMBER_EPSILON
            val newRead = if (shouldRead) true else chapter.read
            val newPage = if (isTarget) entry.progress.position.toLong() else chapter.lastPageRead
            if (newRead == chapter.read && newPage == chapter.lastPageRead) {
                null
            } else {
                ChapterUpdate(id = chapter.id, read = newRead, lastPageRead = newPage)
            }
        }
        if (updates.isNotEmpty()) {
            chapterRepository.updateAllChapters(updates)
        }
    }

    private suspend fun applyAnimeEntry(entry: SyncLibraryEntry, sourceId: Long) {
        val local = animeRepository.getAnimeByUrlAndSourceId(entry.url, sourceId)
        if (entry.deleted) {
            if (local?.favorite == true) {
                animeRepository.updateAnime(
                    AnimeUpdate(id = local.id, favorite = false, dateAdded = 0),
                )
            }
            return
        }
        val animeId = if (local == null) {
            animeRepository.insertAnime(
                Anime.create().copy(
                    source = sourceId,
                    url = entry.url,
                    title = entry.title,
                    favorite = true,
                    dateAdded = entry.updatedAt,
                    anilistId = entry.anilistId,
                ),
            ) ?: return
        } else {
            animeRepository.updateAnime(
                AnimeUpdate(
                    id = local.id,
                    favorite = true,
                    dateAdded = if (local.favorite) local.dateAdded else entry.updatedAt,
                    anilistId = entry.anilistId ?: local.anilistId,
                ),
            )
            local.id
        }
        applyAnimeProgress(animeId, entry)
    }

    private suspend fun applyAnimeProgress(animeId: Long, entry: SyncLibraryEntry) {
        if (entry.progress.number <= 0) return
        val episodes = episodeRepository.getEpisodeByAnimeId(animeId)
        if (episodes.isEmpty()) return
        val updates = episodes.mapNotNull { episode ->
            if (!episode.isRecognizedNumber) return@mapNotNull null
            val isTarget = abs(episode.episodeNumber - entry.progress.number) < NUMBER_EPSILON
            val shouldSeen = episode.episodeNumber <= entry.progress.number + NUMBER_EPSILON
            val newSeen = if (shouldSeen) true else episode.seen
            val newPosition = if (isTarget) entry.progress.position.toLong() else episode.lastSecondSeen
            if (newSeen == episode.seen && newPosition == episode.lastSecondSeen) {
                null
            } else {
                EpisodeUpdate(id = episode.id, seen = newSeen, lastSecondSeen = newPosition)
            }
        }
        if (updates.isNotEmpty()) {
            episodeRepository.updateAllEpisodes(updates)
        }
    }

    // endregion

    private companion object {
        const val LIBRARY_DEBOUNCE_MS = 5_000L
        const val PULL_PAGE_SIZE = 1000
        const val MAX_INLINE_ATTEMPTS = 3
        const val NUMBER_EPSILON = 0.001
        const val SECONDS_THRESHOLD = 100_000_000_000L
    }
}

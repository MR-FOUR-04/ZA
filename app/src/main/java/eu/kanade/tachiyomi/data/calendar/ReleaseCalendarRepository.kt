package eu.kanade.tachiyomi.data.calendar

import eu.kanade.tachiyomi.data.track.TrackerManager
import eu.kanade.tachiyomi.extension.anime.AnimeExtensionManager
import eu.kanade.tachiyomi.extension.manga.MangaExtensionManager
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import mihon.domain.extension.manga.model.MangaContentWarning
import tachiyomi.core.common.util.lang.withIOContext
import tachiyomi.domain.ai.VerseVibeSearch
import tachiyomi.domain.backend.model.VerseWorkKey
import tachiyomi.domain.calendar.CalendarAdultVerdict
import tachiyomi.domain.calendar.CalendarItem
import tachiyomi.domain.calendar.ChapterCadencePredictor
import tachiyomi.domain.calendar.ChapterStamp
import tachiyomi.domain.calendar.MangaPrediction
import tachiyomi.domain.calendar.PredictionConfidence
import tachiyomi.domain.calendar.ReleaseKind
import tachiyomi.domain.entries.anime.model.Anime
import tachiyomi.domain.entries.anime.repository.AnimeRepository
import tachiyomi.domain.entries.manga.model.Manga
import tachiyomi.domain.entries.manga.repository.MangaRepository
import tachiyomi.domain.items.chapter.repository.ChapterRepository
import tachiyomi.domain.items.episode.repository.EpisodeRepository
import tachiyomi.domain.track.anime.repository.AnimeTrackRepository
import tachiyomi.source.local.entries.anime.LocalAnimeSource
import tachiyomi.source.local.entries.manga.LocalMangaSource
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.util.concurrent.ConcurrentHashMap

/**
 * Builds the unified release calendar from the local library:
 * exact AniList airing times for linked anime, cadence predictions
 * for manga. Library-only scope (favorites), no source names, no
 * chapter/episode titles anywhere in the result.
 *
 * Anime without an AniList link get no invented dates; they are
 * counted in [CalendarData.unlinkedAnime] so the UI can hint at
 * linking instead of silently pretending nothing is coming.
 * Matching by title guess is deliberately not done: the wrong show
 * would mean wrong notifications.
 *
 * Adult handling is fail-closed ([CalendarAdultVerdict]): explicit
 * genre tags, NSFW-declared source extensions (the same signal
 * the reader panel gate uses), and AniList verdicts decide; a work
 * no signal can prove non-adult is hidden below the ALL tier.
 *
 * Duplicate library rows collapse before anything renders: anime
 * sharing one AniList id and manga sharing one normalized title
 * keep only the row with the furthest progress, so the calendar
 * and digest never show the same work twice.
 */
class ReleaseCalendarRepository(
    private val animeRepository: AnimeRepository = Injekt.get(),
    private val mangaRepository: MangaRepository = Injekt.get(),
    private val chapterRepository: ChapterRepository = Injekt.get(),
    private val episodeRepository: EpisodeRepository = Injekt.get(),
    private val animeTrackRepository: AnimeTrackRepository = Injekt.get(),
    private val airingRepository: AiringScheduleRepository = AiringScheduleRepository(),
    private val preferences: CalendarPreferences = CalendarPreferences(),
) {

    data class CalendarData(
        val items: List<CalendarItem>,
        /** Works silent far beyond their rhythm; no date is shown. */
        val onBreak: List<CalendarItem>,
        val unlinkedAnime: Int,
        /** Subset of [unlinkedAnime] provably non-adult (hint below ALL). */
        val unlinkedAnimeNonAdult: Int,
        val insufficientManga: Int,
        /** Subset of [insufficientManga] provably non-adult (hint below ALL). */
        val insufficientMangaNonAdult: Int,
        val airingFetchedAtMs: Long,
        val airingStale: Boolean,
    )

    suspend fun load(forceRefresh: Boolean = false): CalendarData = withIOContext {
        val now = System.currentTimeMillis()
        val muted = preferences.mutedWorks().get()
        val anime = animeRepository.getAnimeFavorites()
            .filter { it.status != STATUS_COMPLETED && it.status != STATUS_CANCELLED }
        val manga = mangaRepository.getMangaFavorites()
            .filter { it.status !in MANGA_FINISHED_STATUSES }
        val tracks = animeTrackRepository.getAnimeTracksAsFlow().first()
            .filter { it.trackerId == TrackerManager.ANILIST && it.remoteId > 0L }
            .associateBy { it.animeId }
        val mangaSourceNsfw = mangaSourceWarnings()
        val animeSourceNsfw = animeSourceWarnings()

        // --- Anime: exact AniList schedule --------------------------
        val anilistIdByAnime = anime.mapNotNull { work ->
            val anilistId = tracks[work.id]?.remoteId ?: work.anilistId
            anilistId?.takeIf { it > 0L }?.let { work.id to it }
        }.toMap()
        val unlinked = anime.filter { it.id !in anilistIdByAnime }
        val unlinkedAnime = unlinked.size
        // Hint counts must not leak how many adult-hidden works
        // exist below the ALL tier, so the UI gets a non-adult
        // subset to show there (same fail-closed verdict).
        val unlinkedAnimeNonAdult = unlinked.count { work ->
            !CalendarAdultVerdict.isAdultHidden(
                genreAdult = VerseVibeSearch.hasAdultGenreTag(work.genre.orEmpty()),
                sourceNsfw = animeSourceNsfw[work.source],
            )
        }
        val linkedAnime = anime.filter { it.id in anilistIdByAnime }

        // Local episode progress counts alongside the tracker: a
        // user who watches without tracking has still started the
        // work and should get its airing reminders.
        val semaphore = Semaphore(LOAD_PARALLELISM)
        val localProgress = coroutineScope {
            linkedAnime.map { work ->
                async {
                    semaphore.withPermit {
                        work.id to animeLocalProgress(work, forceRefresh, now)
                    }
                }
            }.awaitAll().toMap()
        }
        fun animeProgress(work: Anime): Double = maxOf(
            tracks[work.id]?.lastEpisodeSeen ?: 0.0,
            localProgress[work.id] ?: 0.0,
        )

        // Same AniList id on several rows (two sources): one row,
        // the furthest-progressed, represents the work.
        val dedupedAnime = linkedAnime
            .groupBy { anilistIdByAnime.getValue(it.id) }
            .values
            .map { rows ->
                rows.maxWithOrNull(
                    compareBy<Anime> { animeProgress(it) }
                        .thenBy { it.thumbnailUrl != null }
                        .thenBy { -it.id },
                ) ?: rows.first()
            }

        val snapshot = airingRepository.schedules(
            dedupedAnime.map { anilistIdByAnime.getValue(it.id) },
            force = forceRefresh,
        )
        val items = mutableListOf<CalendarItem>()
        for (work in dedupedAnime) {
            val anilistId = anilistIdByAnime.getValue(work.id)
            val genreAdult = VerseVibeSearch.hasAdultGenreTag(work.genre.orEmpty())
            val sourceNsfw = animeSourceNsfw[work.source]
            val entries = snapshot.schedules[anilistId].orEmpty()
                .distinctBy { it.episode to it.airingAtSec }
            for (entry in entries) {
                val atMs = entry.airingAtSec * 1000
                if (atMs < now - PAST_WINDOW_MS) continue
                items += CalendarItem(
                    kind = ReleaseKind.ANIME,
                    workId = work.id,
                    title = work.title,
                    coverUrl = work.thumbnailUrl,
                    number = entry.episode.toDouble(),
                    atMs = atMs,
                    exact = true,
                    confidence = null,
                    isAdult = CalendarAdultVerdict.isAdultHidden(
                        genreAdult = genreAdult,
                        sourceNsfw = sourceNsfw,
                        anilistAdult = entry.isAdult,
                    ),
                    muted = "anime:${work.id}" in muted,
                    hasProgress = animeProgress(work) > 0.0,
                )
            }
        }

        // --- Manga: cadence prediction ------------------------------
        // Chapter rows are the heavy load here. Predictions are
        // cached per work (bounded stamp tail + progress) keyed by
        // the work's update fingerprint, so repeat calendar opens
        // and worker sweeps do not reload every chapter of every
        // favorite; a library update changes the fingerprint and
        // the prediction recomputes. The prediction itself is
        // re-derived from cached stamps each load, so overdue /
        // on-break transitions stay current.
        val mangaData = coroutineScope {
            manga.map { work ->
                async {
                    semaphore.withPermit {
                        work to mangaChapterData(work, forceRefresh, now)
                    }
                }
            }.awaitAll()
        }
        // Same normalized title on several rows (two sources):
        // keep the furthest-read row only.
        val dedupedManga = mangaData
            .groupBy { (work, _) ->
                VerseWorkKey.normalizeTitle(work.title)
                    .ifBlank { "id:${work.id}" }
            }
            .values
            .map { rows ->
                rows.maxWithOrNull(
                    compareBy<Pair<Manga, MangaChapterData>> { it.second.progress }
                        .thenBy { it.first.thumbnailUrl != null }
                        .thenBy { -it.first.id },
                ) ?: rows.first()
            }

        val onBreak = mutableListOf<CalendarItem>()
        var insufficientManga = 0
        var insufficientMangaNonAdult = 0
        for ((work, data) in dedupedManga) {
            val prediction: MangaPrediction =
                ChapterCadencePredictor.predict(data.stamps, now)
            val base = CalendarItem(
                kind = ReleaseKind.MANGA,
                workId = work.id,
                title = work.title,
                coverUrl = work.thumbnailUrl,
                number = prediction.nextChapterNumber,
                atMs = prediction.predictedAtMs ?: 0L,
                exact = false,
                confidence = prediction.confidence,
                isAdult = CalendarAdultVerdict.isAdultHidden(
                    genreAdult = VerseVibeSearch.hasAdultGenreTag(work.genre.orEmpty()),
                    sourceNsfw = mangaSourceNsfw[work.source],
                ),
                muted = "manga:${work.id}" in muted,
                hasProgress = true,
                overdueDays = prediction.overdueDays,
            )
            when (prediction.confidence) {
                PredictionConfidence.STEADY,
                PredictionConfidence.IRREGULAR,
                -> if (prediction.predictedAtMs != null) items += base

                PredictionConfidence.ON_BREAK -> onBreak += base

                PredictionConfidence.INSUFFICIENT -> {
                    insufficientManga++
                    if (!base.isAdult) insufficientMangaNonAdult++
                }
            }
        }

        CalendarData(
            items = items.sortedBy { it.atMs },
            onBreak = onBreak.sortedBy { it.title.lowercase() },
            unlinkedAnime = unlinkedAnime,
            unlinkedAnimeNonAdult = unlinkedAnimeNonAdult,
            insufficientManga = insufficientManga,
            insufficientMangaNonAdult = insufficientMangaNonAdult,
            airingFetchedAtMs = snapshot.fetchedAtMs,
            airingStale = snapshot.stale,
        )
    }

    /**
     * Source id -> NSFW verdict for manga: true only for an
     * NSFW-declared extension, false only for an installed SAFE
     * extension or the local source, null/absent (unknown) for a
     * MIXED extension — it carries adult works too, so it proves
     * nothing about this one — or when the extension is
     * uninstalled/unloaded. Unknown fails closed below ALL.
     * Mirrors the reader's `isAdultPanelWork` signal.
     */
    private fun mangaSourceWarnings(): Map<Long, Boolean?> {
        val warnings = mutableMapOf<Long, Boolean?>()
        warnings[LocalMangaSource.ID] = false
        try {
            for (extension in Injekt.get<MangaExtensionManager>()
                .installedExtensionsFlow.value) {
                for (source in extension.sources) {
                    val id = try {
                        source.id
                    } catch (_: Exception) {
                        continue
                    }
                    warnings.mergeSourceWarning(id, extension.contentWarning)
                }
            }
        } catch (_: Exception) {
            // Extension manager unavailable: every non-local source
            // stays unknown and fails closed below ALL.
        }
        return warnings
    }

    /** Anime twin of [mangaSourceWarnings]. */
    private fun animeSourceWarnings(): Map<Long, Boolean?> {
        val warnings = mutableMapOf<Long, Boolean?>()
        warnings[LocalAnimeSource.ID] = false
        try {
            for (extension in Injekt.get<AnimeExtensionManager>()
                .installedExtensionsFlow.value) {
                for (source in extension.sources) {
                    val id = try {
                        source.id
                    } catch (_: Exception) {
                        continue
                    }
                    warnings.mergeSourceWarning(id, extension.contentWarning)
                }
            }
        } catch (_: Exception) {
            // As above: unknown fails closed.
        }
        return warnings
    }

    /**
     * Merge one extension's verdict for a source id that may
     * appear in two extensions: NSFW wins over everything, and
     * unknown (MIXED) wins over SAFE — only an uncontradicted
     * SAFE declaration proves a source non-adult.
     */
    private fun MutableMap<Long, Boolean?>.mergeSourceWarning(
        id: Long,
        warning: MangaContentWarning,
    ) {
        val verdict = CalendarAdultVerdict.sourceNsfw(warning)
        val existing = this[id]
        this[id] = when {
            !containsKey(id) -> verdict
            existing == true || verdict == true -> true
            existing == null || verdict == null -> null
            else -> false
        }
    }

    /** Furthest local episode reached: seen, or partially watched. */
    private suspend fun animeLocalProgress(
        work: Anime,
        forceRefresh: Boolean,
        now: Long,
    ): Double {
        val fingerprint = work.lastUpdate to work.version
        if (!forceRefresh) {
            animeProgressCache[work.id]?.let { cached ->
                if (cached.fingerprint == fingerprint &&
                    now - cached.cachedAtMs <= PROGRESS_CACHE_TTL_MS
                ) {
                    return cached.progress
                }
            }
        }
        val episodes = try {
            episodeRepository.getEpisodeByAnimeId(work.id)
        } catch (_: Exception) {
            emptyList()
        }
        val progress = episodes
            .filter { it.seen || it.lastSecondSeen > 0L }
            .maxOfOrNull { maxOf(it.episodeNumber, 0.0) }
            ?: if (episodes.any { it.seen || it.lastSecondSeen > 0L }) 1.0 else 0.0
        // Zero progress is never cached: watching a first episode
        // changes neither lastUpdate nor version, so a cached zero
        // would keep the work reminder-ineligible until the TTL.
        // Positive progress gets only the short TTL for the same
        // fingerprint-blindness (progress can also be removed).
        if (progress > 0.0) {
            putBounded(
                animeProgressCache,
                work.id,
                CachedProgress(fingerprint, progress, now),
            )
        } else {
            animeProgressCache.remove(work.id)
        }
        return progress
    }

    private suspend fun mangaChapterData(
        work: Manga,
        forceRefresh: Boolean,
        now: Long,
    ): MangaChapterData {
        val fingerprint = work.lastUpdate to work.version
        if (!forceRefresh) {
            mangaChapterCache[work.id]?.let { cached ->
                if (cached.fingerprint == fingerprint &&
                    now - cached.cachedAtMs <= CACHE_TTL_MS
                ) {
                    return cached.data
                }
            }
        }
        val chapters = try {
            chapterRepository.getChapterByMangaId(work.id)
        } catch (_: Exception) {
            emptyList()
        }
        val progress = chapters
            .filter { it.read || it.lastPageRead > 0L }
            .maxOfOrNull { maxOf(it.chapterNumber, 0.0) }
            ?: if (chapters.any { it.read || it.lastPageRead > 0L }) 1.0 else 0.0
        // Bounded tail: the predictor reads only recent gaps, and
        // a bulk-identical stamp source still shows identical
        // stamps inside the tail.
        val stamps = chapters
            .map { ChapterStamp(it.chapterNumber, it.dateUpload) }
            .sortedBy { it.number }
            .takeLast(MAX_CACHED_STAMPS)
        val data = MangaChapterData(stamps = stamps, progress = progress)
        putBounded(
            mangaChapterCache,
            work.id,
            CachedMangaData(fingerprint, data, now),
        )
        return data
    }

    private data class MangaChapterData(
        val stamps: List<ChapterStamp>,
        /** Furthest chapter read (or started), for dedupe. */
        val progress: Double,
    )

    private data class CachedMangaData(
        val fingerprint: Pair<Long, Long>,
        val data: MangaChapterData,
        val cachedAtMs: Long,
    )

    private data class CachedProgress(
        val fingerprint: Pair<Long, Long>,
        val progress: Double,
        val cachedAtMs: Long,
    )

    private companion object {
        // SManga/SAnime status values (source-api).
        const val STATUS_COMPLETED = 2L
        const val STATUS_CANCELLED = 5L
        val MANGA_FINISHED_STATUSES = setOf(2L, 4L, 5L) // completed, publishing finished, cancelled

        /** Week view reaches a little into the past. */
        const val PAST_WINDOW_MS = 7L * 24 * 60 * 60 * 1000
        const val LOAD_PARALLELISM = 8

        /** Prediction/progress caches: bounded size and lifetime. */
        const val MAX_CACHED_STAMPS = 60
        const val MAX_CACHE_ENTRIES = 512
        const val CACHE_TTL_MS = 12L * 60 * 60 * 1000

        /**
         * Anime progress only: its fingerprint (lastUpdate/version)
         * does not move when the user watches, so eligibility must
         * re-derive soon after a watch. Zero is not cached at all.
         */
        const val PROGRESS_CACHE_TTL_MS = 30L * 60 * 1000

        // Shared across screen/worker instances in-process.
        val mangaChapterCache = ConcurrentHashMap<Long, CachedMangaData>()
        val animeProgressCache = ConcurrentHashMap<Long, CachedProgress>()

        fun <V> putBounded(cache: ConcurrentHashMap<Long, V>, key: Long, value: V) {
            if (cache.size >= MAX_CACHE_ENTRIES && !cache.containsKey(key)) {
                // Cheap bound: drop an arbitrary slice rather than
                // tracking LRU order for a best-effort cache.
                cache.keys.take(MAX_CACHE_ENTRIES / 4).forEach { cache.remove(it) }
            }
            cache[key] = value
        }
    }
}

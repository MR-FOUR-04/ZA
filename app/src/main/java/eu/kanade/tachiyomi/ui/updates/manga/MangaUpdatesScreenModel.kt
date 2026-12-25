package eu.kanade.tachiyomi.ui.updates.manga

import android.app.Application
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import cafe.adriel.voyager.core.model.StateScreenModel
import cafe.adriel.voyager.core.model.screenModelScope
import eu.kanade.core.preference.asState
import eu.kanade.core.util.addOrRemove
import eu.kanade.core.util.insertSeparators
import eu.kanade.domain.items.chapter.interactor.SetReadStatus
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.presentation.entries.manga.components.ChapterDownloadAction
import eu.kanade.presentation.updates.manga.MangaUpdatesUiModel
import eu.kanade.tachiyomi.data.download.manga.MangaDownloadCache
import eu.kanade.tachiyomi.data.download.manga.MangaDownloadManager
import eu.kanade.tachiyomi.data.download.manga.model.MangaDownload
import eu.kanade.tachiyomi.data.library.manga.MangaLibraryUpdateJob
import eu.kanade.tachiyomi.data.metadata.WorkMetadataService
import eu.kanade.tachiyomi.extension.manga.MangaExtensionManager
import eu.kanade.tachiyomi.util.lang.toLocalDate
import eu.kanade.tachiyomi.util.system.activeNetworkState
import eu.kanade.tachiyomi.util.system.networkStateFlow
import kotlinx.collections.immutable.PersistentList
import kotlinx.collections.immutable.mutate
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import logcat.LogPriority
import mihon.domain.extension.manga.model.MangaContentWarning
import tachiyomi.core.common.util.lang.launchIO
import tachiyomi.core.common.util.lang.launchNonCancellable
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.entries.manga.interactor.GetManga
import tachiyomi.domain.entries.manga.model.Manga
import tachiyomi.domain.items.chapter.interactor.GetChapter
import tachiyomi.domain.items.chapter.interactor.UpdateChapter
import tachiyomi.domain.items.chapter.model.ChapterUpdate
import tachiyomi.domain.library.service.LibraryPreferences
import tachiyomi.domain.library.unified.UnifiedLibraryLogic
import tachiyomi.domain.source.manga.service.MangaSourceManager
import tachiyomi.domain.updates.manga.interactor.GetMangaUpdates
import tachiyomi.domain.updates.manga.model.MangaUpdatesWithRelations
import tachiyomi.domain.work.AdultPolicy
import tachiyomi.source.local.entries.manga.LocalMangaSource
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.time.ZonedDateTime

class MangaUpdatesScreenModel(
    private val sourceManager: MangaSourceManager = Injekt.get(),
    private val downloadManager: MangaDownloadManager = Injekt.get(),
    private val downloadCache: MangaDownloadCache = Injekt.get(),
    private val updateChapter: UpdateChapter = Injekt.get(),
    private val setReadStatus: SetReadStatus = Injekt.get(),
    private val getUpdates: GetMangaUpdates = Injekt.get(),
    private val getManga: GetManga = Injekt.get(),
    private val getChapter: GetChapter = Injekt.get(),
    private val libraryPreferences: LibraryPreferences = Injekt.get(),
    val snackbarHostState: SnackbarHostState = SnackbarHostState(),
    private val sourcePreferences: SourcePreferences = Injekt.get(),
    private val mangaExtensionManager: MangaExtensionManager = Injekt.get(),
    private val workMetadataService: WorkMetadataService = Injekt.get(),
    private val application: Application = Injekt.get(),
) : StateScreenModel<MangaUpdatesScreenModel.State>(State()) {

    /** Manga ids exact metadata marks 18+; guarded by [adultLock]. */
    private val adultMangaIds = mutableSetOf<Long>()

    /**
     * Entry genre tags by entry id, refreshed by
     * prepareAdultState from the DB row before each publish.
     * The explicit-hentai policy hides an entry whose own
     * tags literally mark it hentai/pornographic. Guarded by
     * [adultLock].
     */
    private val entryGenresById = mutableMapOf<Long, List<String>>()

    /**
     * Conf-3 metadata genres by entry id, landed beside
     * [adultMangaIds]. Only an explicit hentai/pornographic
     * genre hides; mature/ecchi/adult genres do not.
     * Guarded by [adultLock].
     */
    private val metadataGenresById = mutableMapOf<Long, List<String>>()

    /**
     * Terminally attempted identities by entry id, fingerprinted
     * by the full identity (AniList id, title, source, url and
     * manual-match proof). A changed fingerprint (manual
     * match confirmed, title edited, stored id written)
     * re-resolves, so a newly-known-adult title hides without
     * process death. Prepare prunes marks whose fingerprint
     * left the current rows, so the map stays bounded by the
     * current list; a returning title re-resolves through
     * the store seed and the next pass.
     */
    private val attemptedAdultFingerprints = mutableMapOf<Long, String>()

    /**
     * Identities this session settled non-adult (conf-3
     * false or NoMatch), by entry id. Prepare clears a
     * retained flag only for a current identity in this
     * set: attempted alone cannot prove settlement (a
     * guarded match marks attempted too), and the verdict
     * store's false cannot tell a settled record from no
     * record at all. Prepare prunes fingerprints that left
     * the current rows; a returning title re-settles
     * through the store seed and the next pass. Guarded by
     * [adultLock].
     */
    private val settledNonAdultFingerprints =
        mutableMapOf<Long, MutableSet<String>>()

    /**
     * Identity-changed titles resolve first in the next pass.
     * An id leaves the set only on a terminal metadata
     * answer, so a cancelled pass never loses the expedite.
     * Guarded by [adultLock].
     */
    private val priorityIds = mutableSetOf<Long>()

    /** Priority ids the running pass already heads with. */
    private var runningPriorityIds: Set<Long> = emptySet()

    /**
     * Identity fingerprints the running pass is
     * resolving, snapshotted from the known rows at pass
     * start and refreshed per id as the pass reads each
     * row. A title whose current fingerprint differs
     * changed identity after the pass took its snapshot
     * — including ids the pass already went past — so
     * prepare expedites the pass instead of leaving the
     * new identity to the pass's tail. Guarded by
     * [adultLock].
     */
    private var runningFingerprints: Map<Long, String> = emptyMap()

    /** An identity change asked the running pass to restart. */
    private var resolveRestartRequested = false

    /**
     * Latest entry per id, for persisted-verdict seeding
     * before the first publish. Guarded by [adultLock];
     * refreshed whenever the list item's title or source
     * disagrees with the cached entry.
     */
    private val knownManga = mutableMapOf<Long, Manga>()

    /** The one running resolve pass; guarded by [adultLock]. */
    @Volatile
    private var resolveJob: Job? = null

    /** Bounded retry for failed lookups; a fresh pass supersedes it. */
    @Volatile
    private var retryJob: Job? = null

    /** True between deciding to launch a pass and publishing its job. */
    private var resolveStarting = false

    /** A resolve pass asked for while one was running; runs once after. */
    private var resolveQueued = false
    private val adultLock = Any()
    private val adultVersion = MutableStateFlow(0)

    /** Latest list emission, for reconnect healing. */
    @Volatile
    private var lastUpdates: List<MangaUpdatesWithRelations> = emptyList()

    private val _events: Channel<Event> = Channel(Int.MAX_VALUE)
    val events: Flow<Event> = _events.receiveAsFlow()

    val lastUpdated by libraryPreferences.lastUpdatedTimestamp().asState(screenModelScope)

    // First and last selected index in list
    private val selectedPositions: Array<Int> = arrayOf(-1, -1)
    private val selectedChapterIds: HashSet<Long> = HashSet()

    init {
        // Reconnect heals unresolved titles on its own: bounded
        // retries can exhaust while offline, and reconnecting
        // alone emits no list change to retry on.
        screenModelScope.launchIO {
            var wasOnline = application.activeNetworkState().isOnline
            application.networkStateFlow().collect { networkState ->
                val online = networkState.isOnline
                if (online && !wasOnline) {
                    resolveAdultInBackground(lastUpdates)
                }
                wasOnline = online
            }
        }
        screenModelScope.launchIO {
            // Set date limit for recent chapters
            val limit = ZonedDateTime.now().minusMonths(3).toInstant()

            // Known-adult titles are filtered at the list level,
            // live on tier and extension-warning changes — the
            // same rule Library applies.
            combine(
                combine(
                    // No distinctUntilChanged on this subscribe:
                    // relations equality excludes the AniList id
                    // and url, so a manual confirm would emit an
                    // equal list and never re-resolve. Every
                    // emission re-runs prepareAdultState instead,
                    // whose fingerprint cache skips settled
                    // lookups, and passes stay single-flight.
                    getUpdates.subscribe(limit),
                    downloadCache.changes,
                    downloadManager.queueState,
                ) { updates, _, _ -> updates },
                combine(
                    sourcePreferences.mangaContentTierChanges(),
                    mangaExtensionManager.installedExtensionsFlow,
                    mangaExtensionManager.isInitialized,
                    adultVersion,
                ) { tier, extensions, extensionsReady, _ ->
                    Triple(tier, extensions, extensionsReady)
                },
            ) { updates, tierData ->
                val (tier, extensions, extensionsReady) = tierData
                // An id-throwing source drops out of the map;
                // the failure holds readiness down so its
                // updates fail closed instead of reading as
                // uninstalled (visible).
                var anyIdFailure = false
                val warnings = extensions
                    .flatMap { extension ->
                        extension.sources.mapNotNull { source ->
                            val id = runCatching { source.id }.getOrNull()
                            if (id == null) {
                                anyIdFailure = true
                            }
                            id?.let { it to extension.contentWarning }
                        }
                    }
                    .toMap()
                val effectiveReady = extensionsReady && !anyIdFailure
                // Seed persisted verdicts and detect
                // identity changes before anything
                // publishes, so a proven-explicit title never
                // flashes visible on a cold start.
                prepareAdultState(updates)
                val (adultSnapshot, entryGenresSnapshot, metadataGenresSnapshot) =
                    synchronized(adultLock) {
                        Triple(
                            adultMangaIds.toSet(),
                            entryGenresById.toMap(),
                            metadataGenresById.toMap(),
                        )
                    }
                val hiddenUpdates = updates.filter { update ->
                    val warning = when {
                        update.sourceId == LocalMangaSource.ID -> MangaContentWarning.SAFE

                        warnings.containsKey(update.sourceId) -> warnings[update.sourceId]

                        // Unknown/pre-init warning is not
                        // NSFW evidence: never false-hide.
                        else -> null
                    }
                    UnifiedLibraryLogic.mangaHiddenByTier(
                        warning = warning,
                        tier = tier,
                        entryGenres = entryGenresSnapshot[update.mangaId],
                        metadataGenres = metadataGenresSnapshot[update.mangaId],
                        metadataAdult = if (update.mangaId in adultSnapshot) true else null,
                        // Snapshot verdicts only land at conf 3
                        // (or retained/persisted conf-3); absent
                        // is unknown and cannot hide.
                        metadataConfidence = if (
                            update.mangaId in adultSnapshot ||
                            metadataGenresSnapshot.containsKey(update.mangaId)
                        ) {
                            3
                        } else {
                            null
                        },
                    )
                }
                val hiddenChapterIds = hiddenUpdates.map { it.chapterId }.toSet()
                val visible = updates.filter { it.chapterId !in hiddenChapterIds }
                // Hidden titles keep their fetch dates so the
                // notice count can scope itself to the day
                // filter actually on screen.
                val hiddenTitleDates = hiddenUpdates.map { it.mangaId to it.dateFetch }
                UpdatesTierResult(updates, visible, hiddenTitleDates, effectiveReady)
            }
                .catch {
                    logcat(LogPriority.ERROR, it)
                    _events.send(Event.InternalError)
                }
                .collectLatest { result ->
                    // Selection loses tier-hidden chapters for
                    // good: raising the tier later must not
                    // resurrect a selection the user can no
                    // longer see (Library's prune rule).
                    val visibleChapterIds = result.visible.map { it.chapterId }.toSet()
                    selectedChapterIds.retainAll(visibleChapterIds)
                    // Range anchors index into the visible list,
                    // so any prune that shifts indices recomputes
                    // them — not only a prune that empties the
                    // selection. Stale anchors would select the
                    // wrong range on the next shift-tap.
                    val selectedIndices = result.visible
                        .mapIndexedNotNull { index, update ->
                            index.takeIf { update.chapterId in selectedChapterIds }
                        }
                    selectedPositions[0] = selectedIndices.firstOrNull() ?: -1
                    selectedPositions[1] = selectedIndices.lastOrNull() ?: -1
                    mutableState.update {
                        it.copy(
                            isLoading = false,
                            items = result.visible.toUpdateItems(),
                            hiddenAdultTitleDates = result.hiddenTitleDates,
                            extensionsReady = result.extensionsReady,
                        )
                    }
                    lastUpdates = result.updates
                    resolveAdultInBackground(result.updates)
                }
        }

        screenModelScope.launchIO {
            merge(downloadManager.statusFlow(), downloadManager.progressFlow())
                .catch { logcat(LogPriority.ERROR, it) }
                .collect(this@MangaUpdatesScreenModel::updateDownloadState)
        }
    }

    /**
     * Full identity fingerprint: AniList id, title, source,
     * url and the manual-match proof key, length-prefixed
     * so no field boundary can collide. A manual match
     * confirmed to the already-stored id changes only the
     * proof key, and still re-resolves in-session.
     */
    private fun mangaFingerprint(manga: Manga): String {
        val proofKey = workMetadataService.manualMatchProofKey(
            title = manga.title,
            isAnime = false,
            anilistId = manga.anilistId,
            entrySourceId = manga.source,
            entryUrl = manga.url,
        )
        return "${manga.anilistId ?: 0}|${manga.title.length}:${manga.title}|" +
            "${manga.source}|${manga.url.length}:${manga.url}|" +
            "${proofKey.length}:$proofKey"
    }

    /**
     * Seeds retained adult flags from persisted verdicts and
     * detects identity changes before the list publishes.
     * A persisted adult verdict holds until this session's
     * answer settles; seeding adds only while the current
     * identity's persisted verdict is adult, a settled
     * identity is never re-seeded over its own answer,
     * and a current identity settled non-adult this
     * session clears any flag an earlier identity left
     * behind. A previous session's settled-non-adult
     * record alone does not clear: the store's false
     * cannot tell a settled record from no record, so
     * such a title keeps its flag until this session's
     * expedited re-landing settles it — one lookup,
     * fail-closed.
     * Identity-changed titles join [priorityIds]. A
     * running pass is expedited when the priority set
     * gained ids it does not already head with, or when
     * a title's fingerprint moved away from the running
     * pass's snapshot (already-passed ids included), so
     * an emission burst cannot re-cancel the expedited
     * rerun and the priority title hides within one
     * lookup.
     *
     * One-emission bound: a landing that clobbers a
     * just-flipped identity strands at most one
     * emission, and the strand terminates on the first
     * flip-free prepare. The bound does not rest on
     * adultVersion bumps — a landing that changes no
     * flag bumps nothing — but on (a) a row-field
     * identity change is a DB write, so the next
     * prepare fetches the current row and re-judges
     * it, and (b) a proof-only change is harmless
     * under clobber because the fingerprint reads the
     * manual-match proof live at lock time.
     */
    private suspend fun prepareAdultState(updates: List<MangaUpdatesWithRelations>) {
        val itemsById = updates.distinctBy { it.mangaId }.associateBy { it.mangaId }
        synchronized(adultLock) {
            priorityIds.retainAll(itemsById.keys)
            knownManga.keys.retainAll(itemsById.keys)
            entryGenresById.keys.retainAll(itemsById.keys)
            metadataGenresById.keys.retainAll(itemsById.keys)
        }
        // Entry rows re-read in parallel (bounded): the
        // relations item carries no AniList id or url, so
        // only the DB row proves the current identity, and
        // a sequential re-read per title made every
        // emission cost N round-trips. The bookkeeping
        // below still applies in list order under the
        // lock, so seeding and expedition judge exactly
        // as before; the cached entry only covers a
        // failed read.
        val items = itemsById.values.toList()
        val fetchedRows = coroutineScope {
            val semaphore = Semaphore(PREPARE_FETCH_PERMITS)
            items.map { item ->
                async {
                    semaphore.withPermit {
                        try {
                            getManga.await(item.mangaId)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            null
                        }
                    }
                }
            }.awaitAll()
        }
        var runningDrifted = false
        items.zip(fetchedRows).forEach { (item, fetched) ->
            val mangaId = item.mangaId
            if (fetched != null) {
                synchronized(adultLock) { knownManga[mangaId] = fetched }
            }
            val manga = fetched ?: synchronized(adultLock) { knownManga[mangaId] }
            if (manga == null) return@forEach
            // The entry's own genre tags are known before
            // publish, so an explicit-tagged title hides
            // below ALL without waiting for metadata, and a
            // mature/ecchi/adult-tagged one never does.
            synchronized(adultLock) {
                entryGenresById[mangaId] = manga.genre.orEmpty()
            }
            val fingerprint = mangaFingerprint(manga)
            val settled = synchronized(adultLock) {
                val attempted = attemptedAdultFingerprints[mangaId]
                if (attempted != null && attempted != fingerprint) {
                    priorityIds += mangaId
                }
                // A fingerprint that moved away from the
                // running pass's snapshot changed identity
                // after the pass took it — even with a
                // null attempted mark (a failed lookup),
                // and even when the pass already went
                // past this id. It joins the priority
                // set and expedites the pass instead of
                // waiting out its tail.
                val runningFingerprint = runningFingerprints[mangaId]
                if (runningFingerprint != null &&
                    runningFingerprint != fingerprint &&
                    attempted != fingerprint
                ) {
                    priorityIds += mangaId
                    runningDrifted = true
                }
                attempted == fingerprint
            }
            // An unreadable verdict store seeds every
            // unsettled title as adult; under the
            // explicit-only policy that flag alone hides
            // nothing — it only completes the combination
            // arm for NSFW-source titles until each
            // title's verdict settles again.
            val persistedAdult = !settled &&
                workMetadataService.persistedAdultVerdict(
                    isAnime = false,
                    entrySourceId = manga.source,
                    entryUrl = manga.url,
                    identityFingerprint = fingerprint,
                )
            synchronized(adultLock) {
                // Re-validate against the current known
                // row, not the row this prepare fetched: a
                // landing since the fetch can have settled
                // a newer identity non-adult and removed
                // the flag, and seeding from the stale
                // fingerprint would strand that settled
                // title hidden (later prepares see it
                // settled and never re-seed or clear). The
                // current identity owns the flag: a current
                // identity settled non-adult this session
                // clears it, an unsettled one retains it,
                // and seeding adds only while the current
                // identity's persisted verdict is adult.
                val currentRow = knownManga[mangaId] ?: manga
                val currentFingerprint = mangaFingerprint(currentRow)
                if (settledNonAdultFingerprints[mangaId]
                        ?.contains(currentFingerprint) == true
                ) {
                    adultMangaIds -= mangaId
                    metadataGenresById.remove(mangaId)
                } else {
                    // Same-fingerprint re-check,
                    // belt-and-braces: this model's own
                    // settled non-adult landing writes
                    // attempted and settled together in
                    // one landing lock, so the settled
                    // branch above already owns that case
                    // and this arm cannot be reached by
                    // it. The arm covers a store verdict
                    // flipped to non-adult without this
                    // model's settled set moving (another
                    // surface recording the verdict after
                    // an attempted mark here). A guarded
                    // landing records nothing, so the
                    // seeded flag still lands. A moved
                    // identity instead answers its own
                    // persisted verdict.
                    val currentPersistedAdult =
                        if (currentFingerprint == fingerprint && persistedAdult) {
                            !(
                                attemptedAdultFingerprints[mangaId] == fingerprint &&
                                    !workMetadataService.persistedAdultVerdict(
                                        isAnime = false,
                                        entrySourceId = manga.source,
                                        entryUrl = manga.url,
                                        identityFingerprint = fingerprint,
                                    )
                                )
                        } else {
                            workMetadataService.persistedAdultVerdict(
                                isAnime = false,
                                entrySourceId = currentRow.source,
                                entryUrl = currentRow.url,
                                identityFingerprint = currentFingerprint,
                            )
                        }
                    if (currentPersistedAdult) {
                        adultMangaIds += mangaId
                    }
                }
            }
        }
        synchronized(adultLock) {
            // Prune the settled and attempted bookkeeping
            // to the current rows' fingerprints, like
            // priorityIds and knownManga above: both stay
            // bounded by the current list instead of
            // growing with every identity flip of the
            // session. Pruning strands nothing — a title
            // whose entry leaves the view and returns
            // re-settles through the store seed in the
            // loop above (a persisted adult verdict
            // re-hides it; otherwise any retained flag
            // holds fail-closed) and the next pass
            // re-lands its verdict.
            val currentFingerprints = knownManga.values
                .map { mangaFingerprint(it) }
                .toSet()
            attemptedAdultFingerprints.entries.retainAll { (_, fingerprint) ->
                fingerprint in currentFingerprints
            }
            settledNonAdultFingerprints.values.forEach { fingerprints ->
                fingerprints.retainAll(currentFingerprints)
            }
            settledNonAdultFingerprints.entries.retainAll { (_, fingerprints) ->
                fingerprints.isNotEmpty()
            }
            val priorityGained = priorityIds.any { it !in runningPriorityIds }
            if ((priorityGained || runningDrifted) &&
                (resolveJob?.isActive == true || resolveStarting)
            ) {
                resolveQueued = true
                if (resolveStarting) {
                    resolveRestartRequested = true
                } else {
                    resolveJob?.cancel()
                }
            }
        }
    }

    /**
     * Abandons the running pass for an expedited restart:
     * the changed title resolves first in the rerun, so its
     * visibility window is one lookup. Always throws.
     */
    private fun restartResolveForIdentityChange(mangaId: Long): Nothing {
        synchronized(adultLock) {
            priorityIds += mangaId
            resolveRestartRequested = true
            resolveQueued = true
        }
        throw CancellationException("Updates entry identity changed")
    }

    /**
     * Whether a landing's fingerprint no longer matches
     * the newest row prepare (or the pass's own
     * re-reads) has seen for this id. Judged inside the
     * mutation lock, so the check and the flag mutation
     * it gates are atomic against prepare. Caller must
     * hold [adultLock].
     */
    private fun landingDriftedLocked(mangaId: Long, fingerprint: String): Boolean {
        val known = knownManga[mangaId] ?: return false
        return mangaFingerprint(known) != fingerprint
    }

    /**
     * Completes a landing whose mutation-lock
     * re-validation found the entry already
     * re-identified: A's flag mutation was skipped
     * inside the lock (the retained flag stands), an
     * adult verdict is re-recorded at the current
     * identity when a record existed pre-landing (under
     * A's fingerprint, or under the current one), and
     * the expedited rerun settles the current identity.
     * Always throws.
     */
    private fun finishDriftedLanding(
        mangaId: Long,
        knownRow: Manga?,
        persistedBefore: Boolean,
        restoreChanged: Boolean,
        fallbackSource: Long,
        fallbackUrl: String,
        fallbackFingerprint: String,
    ): Nothing {
        val knownFingerprint = knownRow?.let { mangaFingerprint(it) }
        val persistedNow = knownRow != null &&
            knownFingerprint != null &&
            workMetadataService.persistedAdultVerdict(
                isAnime = false,
                entrySourceId = knownRow.source,
                entryUrl = knownRow.url,
                identityFingerprint = knownFingerprint,
            )
        var changed = restoreChanged
        if (persistedNow) {
            synchronized(adultLock) {
                if (adultMangaIds.add(mangaId)) changed = true
            }
        }
        if (persistedBefore || persistedNow) {
            synchronized(adultLock) {
                // The re-record below settles the current
                // identity adult again: it no longer proves
                // settled non-adult for prepare.
                settledNonAdultFingerprints[mangaId]
                    ?.remove(knownFingerprint ?: fallbackFingerprint)
            }
            workMetadataService.recordSettledAdultVerdict(
                isAnime = false,
                entrySourceId = knownRow?.source ?: fallbackSource,
                entryUrl = knownRow?.url ?: fallbackUrl,
                identityFingerprint = knownFingerprint ?: fallbackFingerprint,
                isAdult = true,
            )
        }
        if (changed) {
            adultVersion.update { it + 1 }
        }
        restartResolveForIdentityChange(mangaId)
    }

    /**
     * Resolves conf-3 18+ flags for update titles in the
     * background (cached by the metadata service), so a title
     * from a safe source that exact metadata marks adult also
     * leaves the list below ALL. One pass runs at a time: a
     * fresh trigger (emission, reconnect) supersedes any
     * delayed retry chain instead of running beside it, and
     * an ask that lands mid-pass reruns once after it.
     * Identity-changed titles head the pass, verdicts
     * publish per landing, and a verdict whose entry
     * identity drifted mid-lookup is discarded for an
     * expedited rerun. Retry spacing grows (15s, 30s, 45s)
     * so the chain spans the metadata service's 60s
     * rate-limit cooldown, and one final retry follows
     * five quiet minutes after the chain exhausts.
     */
    private fun resolveAdultInBackground(updates: List<MangaUpdatesWithRelations>) {
        startResolvePass(updates.map { it.mangaId }.distinct(), attempt = 0, fresh = true)
    }

    private fun startResolvePass(
        ids: List<Long>,
        attempt: Int,
        fresh: Boolean,
        isFinalRetry: Boolean = false,
    ) {
        // Decide-and-reserve under the lock, mirroring Library:
        // a fresh trigger cancels the delayed retry chain, and
        // a second caller can never launch a duplicate pass.
        // Identity-changed titles head the pass.
        val orderedIds = synchronized(adultLock) {
            if (fresh) {
                retryJob?.cancel()
                retryJob = null
            }
            if (ids.isEmpty()) return
            if (resolveJob?.isActive == true || resolveStarting) {
                resolveQueued = true
                return
            }
            resolveStarting = true
            resolveRestartRequested = false
            runningPriorityIds = priorityIds.toSet()
            runningFingerprints = ids.mapNotNull { id ->
                knownManga[id]?.let { id to mangaFingerprint(it) }
            }.toMap()
            ids.sortedBy { if (it in priorityIds) 0 else 1 }
        }
        val job = try {
            screenModelScope.launchIO {
                val failedIds = mutableListOf<Long>()
                orderedIds.forEach { mangaId ->
                    // Attempted is marked only on a terminal
                    // metadata answer (Success or NoMatch). A
                    // Failure — offline cold start, a 429
                    // cooldown — leaves the id unattempted, so
                    // the retry chain, the next updates emission or a
                    // reconnect retries it instead of burning
                    // the one attempt for the session.
                    val manga = try {
                        getManga.await(mangaId)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        null
                    }
                    if (manga == null) {
                        failedIds += mangaId
                        return@forEach
                    }
                    synchronized(adultLock) { knownManga[mangaId] = manga }
                    val fingerprint = mangaFingerprint(manga)
                    val alreadyAttempted = synchronized(adultLock) {
                        runningFingerprints = runningFingerprints + (mangaId to fingerprint)
                        attemptedAdultFingerprints[mangaId] == fingerprint
                    }
                    if (alreadyAttempted) return@forEach
                    val result = try {
                        workMetadataService.getMetadataResult(
                            title = manga.title,
                            isAnime = false,
                            anilistId = manga.anilistId,
                            entrySourceId = manga.source,
                            entryUrl = manga.url,
                        )
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        WorkMetadataService.MetadataResult.Failure()
                    }
                    // Stale-landing guard: re-read the entry.
                    // A verdict for an identity the entry no
                    // longer has is discarded, never published,
                    // and the expedited rerun resolves the
                    // current identity first. A retained adult
                    // flag is never cleared by a discarded
                    // verdict, even across two identity changes
                    // during one lookup.
                    val current = try {
                        getManga.await(mangaId)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        null
                    }
                    if (current == null) {
                        // Gone or unreadable: publish nothing
                        // for it. A title still in the list
                        // retries through the failure chain.
                        if (lastUpdates.any { it.mangaId == mangaId }) {
                            failedIds += mangaId
                        }
                        return@forEach
                    }
                    synchronized(adultLock) { knownManga[mangaId] = current }
                    if (mangaFingerprint(current) != fingerprint) {
                        restartResolveForIdentityChange(mangaId)
                    }
                    // The retained state this landing must
                    // not clear for a newer identity: a
                    // verdict settled for identity A never
                    // clears identity B's retained flag,
                    // and the fingerprint-scoped record
                    // below settles A only. The flag
                    // mutation waits until after the record
                    // and its re-verify, and re-validates
                    // against the prepare-maintained known
                    // row inside the mutation lock — the
                    // re-reads narrow the verify→mutate
                    // window, the locked re-validation is
                    // what closes it for any identity
                    // change prepare has seen, and a change
                    // landing after both is seeded back by
                    // prepare before the next publish.
                    val retainedBefore = synchronized(adultLock) {
                        mangaId in adultMangaIds
                    }
                    val persistedBefore = workMetadataService.persistedAdultVerdict(
                        isAnime = false,
                        entrySourceId = current.source,
                        entryUrl = current.url,
                        identityFingerprint = fingerprint,
                    )
                    var settled = false
                    var settledAdult: Boolean? = null
                    // The flag this verdict would publish:
                    // conf-3 isAdult, false for a settled
                    // NoMatch, null when the answer settles
                    // nothing (guarded match, failure).
                    var adultAfterSettlement: Boolean? = null

                    // Conf-3 metadata genres for the explicit
                    // arm; null when the answer settles
                    // nothing (guarded match, failure).
                    var settledMetadataGenres: List<String>? = null
                    when (result) {
                        is WorkMetadataService.MetadataResult.Success -> {
                            val metadata = result.metadata
                            if (metadata.matchConfidence == 3) {
                                settled = true
                                settledAdult = metadata.isAdult
                                adultAfterSettlement = metadata.isAdult
                                settledMetadataGenres = metadata.genres
                            }
                        }

                        is WorkMetadataService.MetadataResult.NoMatch -> {
                            settled = true
                            adultAfterSettlement = false
                        }

                        is WorkMetadataService.MetadataResult.Failure -> {
                            failedIds += mangaId
                        }
                    }
                    if (settled) {
                        workMetadataService.recordSettledAdultVerdict(
                            isAnime = false,
                            entrySourceId = current.source,
                            entryUrl = current.url,
                            identityFingerprint = fingerprint,
                            isAdult = settledAdult,
                        )
                        // Post-record re-verify: identity B
                        // can commit between the re-read
                        // above and the record just written.
                        // If the entry drifted from the
                        // claimed fingerprint, A's settlement
                        // must not publish-clear B: the
                        // retained flag was never mutated, an
                        // adult verdict is re-recorded at B
                        // when a record existed pre-landing,
                        // and the expedited rerun settles B.
                        // B can still commit after this
                        // re-read; the mutation-lock
                        // re-validation below catches that
                        // case. An unreadable re-read fails
                        // closed the same way; the rerun
                        // retries it.
                        val verified = try {
                            getManga.await(mangaId)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            null
                        }
                        val verifiedFingerprint = verified?.let { mangaFingerprint(it) }
                        if (verifiedFingerprint != fingerprint) {
                            if (verified != null) {
                                synchronized(adultLock) {
                                    knownManga[mangaId] = verified
                                }
                            }
                            var restoreChanged = false
                            synchronized(adultLock) {
                                if ((
                                        retainedBefore ||
                                            persistedBefore ||
                                            adultAfterSettlement == true
                                        ) &&
                                    adultMangaIds.add(mangaId)
                                ) {
                                    restoreChanged = true
                                }
                                if (persistedBefore) {
                                    // The re-record below
                                    // settles this identity
                                    // adult again: it no
                                    // longer proves settled
                                    // non-adult for prepare.
                                    settledNonAdultFingerprints[mangaId]
                                        ?.remove(
                                            verifiedFingerprint ?: fingerprint,
                                        )
                                }
                            }
                            if (persistedBefore) {
                                workMetadataService.recordSettledAdultVerdict(
                                    isAnime = false,
                                    entrySourceId = verified?.source
                                        ?: current.source,
                                    entryUrl = verified?.url ?: current.url,
                                    identityFingerprint = verifiedFingerprint
                                        ?: fingerprint,
                                    isAdult = true,
                                )
                            }
                            if (restoreChanged) {
                                adultVersion.update { it + 1 }
                            }
                            restartResolveForIdentityChange(mangaId)
                        }
                    }
                    // The verdict stands for the current
                    // identity: mark it attempted and apply
                    // its flag. A guarded match marks
                    // attempted too (terminal answer) and
                    // retains any flag; a failure marks
                    // nothing. Publish per landing, not at
                    // pass end: a proven-adult title leaves
                    // the list as soon as its own answer
                    // lands.
                    var landingChanged = false
                    var driftedAtMutation = false
                    var driftedKnownRow: Manga? = null
                    synchronized(adultLock) {
                        if (landingDriftedLocked(mangaId, fingerprint)) {
                            // The entry was re-identified
                            // after the re-verify above:
                            // apply nothing of A's verdict.
                            // The retained flag stands (set
                            // when a retained or persisted
                            // adult state, or A's own adult
                            // verdict, says so), and the
                            // restore path below re-records
                            // and expedites.
                            driftedAtMutation = true
                            driftedKnownRow = knownManga[mangaId]
                            if ((
                                    retainedBefore ||
                                        persistedBefore ||
                                        adultAfterSettlement == true
                                    ) &&
                                adultMangaIds.add(mangaId)
                            ) {
                                landingChanged = true
                            }
                        } else {
                            when (result) {
                                is WorkMetadataService.MetadataResult.Success -> {
                                    attemptedAdultFingerprints[mangaId] = fingerprint
                                    priorityIds -= mangaId
                                    settledMetadataGenres?.let { genres ->
                                        val wasExplicit = AdultPolicy.hasExplicitTag(
                                            metadataGenresById[mangaId],
                                        )
                                        metadataGenresById[mangaId] = genres
                                        if (wasExplicit !=
                                            AdultPolicy.hasExplicitTag(genres)
                                        ) {
                                            // The explicit-genre verdict
                                            // flips visibility on its
                                            // own; publish it now.
                                            landingChanged = true
                                        }
                                    }
                                    if (adultAfterSettlement == true) {
                                        settledNonAdultFingerprints[mangaId]
                                            ?.remove(fingerprint)
                                        if (adultMangaIds.add(mangaId)) {
                                            landingChanged = true
                                        }
                                    } else if (adultAfterSettlement == false) {
                                        settledNonAdultFingerprints
                                            .getOrPut(mangaId) { mutableSetOf() } += fingerprint
                                        if (adultMangaIds.remove(mangaId)) {
                                            landingChanged = true
                                        }
                                    }
                                }

                                is WorkMetadataService.MetadataResult.NoMatch -> {
                                    attemptedAdultFingerprints[mangaId] = fingerprint
                                    priorityIds -= mangaId
                                    // No exact match for this
                                    // identity: a flag from a
                                    // previous identity is no
                                    // longer proven and must not
                                    // linger.
                                    settledNonAdultFingerprints
                                        .getOrPut(mangaId) { mutableSetOf() } += fingerprint
                                    if (adultMangaIds.remove(mangaId)) {
                                        landingChanged = true
                                    }
                                    if (AdultPolicy.hasExplicitTag(
                                            metadataGenresById.remove(mangaId),
                                        )
                                    ) {
                                        landingChanged = true
                                    }
                                }

                                is WorkMetadataService.MetadataResult.Failure -> Unit
                            }
                        }
                    }
                    if (driftedAtMutation) {
                        finishDriftedLanding(
                            mangaId = mangaId,
                            knownRow = driftedKnownRow,
                            persistedBefore = persistedBefore,
                            restoreChanged = landingChanged,
                            fallbackSource = current.source,
                            fallbackUrl = current.url,
                            fallbackFingerprint = fingerprint,
                        )
                    }
                    if (landingChanged) {
                        adultVersion.update { it + 1 }
                    }
                }
                // Bounded retry for failed lookups: the next
                // emission retries too, but a quiet screen must
                // not wait for one — an offline cold start heals
                // itself once the network answers. Spacing grows
                // (15s, 30s, 45s; 90s cumulative) so a 429 at
                // pass 0 heals at +90s, past the 60s cooldown,
                // with no tap, reconnect or restart.
                if (failedIds.isNotEmpty()) {
                    val retryIds = failedIds.toList()
                    when {
                        attempt < MAX_ADULT_RESOLUTION_RETRIES -> {
                            synchronized(adultLock) {
                                retryJob?.cancel()
                                retryJob = screenModelScope.launchIO {
                                    delay(ADULT_RESOLUTION_RETRY_DELAY_MS * (attempt + 1))
                                    startResolvePass(retryIds, attempt + 1, fresh = false)
                                }
                            }
                        }

                        !isFinalRetry -> {
                            // One final retry after five quiet
                            // minutes: a double rate-limit can
                            // exhaust the chain on a screen that
                            // never emits again. A fresh trigger
                            // supersedes it; if it fails too, the
                            // next trigger owns the heal.
                            synchronized(adultLock) {
                                retryJob?.cancel()
                                retryJob = screenModelScope.launchIO {
                                    delay(FINAL_ADULT_RETRY_DELAY_MS)
                                    startResolvePass(
                                        retryIds,
                                        attempt,
                                        fresh = false,
                                        isFinalRetry = true,
                                    )
                                }
                            }
                        }

                        else -> Unit
                    }
                }
            }
        } catch (_: Exception) {
            // A launch that never happened must not wedge every
            // later pass behind the starting flag.
            synchronized(adultLock) { resolveStarting = false }
            return
        }
        val restartOnPublish = synchronized(adultLock) {
            resolveJob = job
            resolveStarting = false
            // An identity change that landed while this pass
            // was starting could not cancel it yet; cancel now
            // so the expedited rerun starts at once.
            resolveRestartRequested
        }
        job.invokeOnCompletion {
            val rerun = synchronized(adultLock) {
                if (resolveJob === job) {
                    resolveJob = null
                    runningPriorityIds = emptySet()
                    runningFingerprints = emptyMap()
                }
                val queued = resolveQueued || resolveRestartRequested
                resolveQueued = false
                resolveRestartRequested = false
                queued
            }
            if (rerun) resolveAdultInBackground(lastUpdates)
        }
        if (restartOnPublish) job.cancel()
    }

    private fun List<MangaUpdatesWithRelations>.toUpdateItems(): PersistentList<MangaUpdatesItem> {
        return this
            .map { update ->
                val activeDownload = downloadManager.getQueuedDownloadOrNull(update.chapterId)
                val downloaded = downloadManager.isChapterDownloaded(
                    update.chapterName,
                    update.scanlator,
                    update.mangaTitle,
                    update.sourceId,
                )
                val downloadState = when {
                    activeDownload != null -> activeDownload.status
                    downloaded -> MangaDownload.State.DOWNLOADED
                    else -> MangaDownload.State.NOT_DOWNLOADED
                }
                MangaUpdatesItem(
                    update = update,
                    downloadStateProvider = { downloadState },
                    downloadProgressProvider = { activeDownload?.progress ?: 0 },
                    selected = update.chapterId in selectedChapterIds,
                )
            }
            .toPersistentList()
    }

    fun updateLibrary(): Boolean {
        val started = MangaLibraryUpdateJob.startNow(Injekt.get<Application>())
        screenModelScope.launch {
            _events.send(Event.LibraryUpdateTriggered(started))
        }
        return started
    }

    /**
     * Update status of chapters.
     *
     * @param download download object containing progress.
     */
    private fun updateDownloadState(download: MangaDownload) {
        mutableState.update { state ->
            val newItems = state.items.mutate { list ->
                val modifiedIndex = list.indexOfFirst { it.update.chapterId == download.chapter.id }
                if (modifiedIndex < 0) return@mutate

                val item = list[modifiedIndex]
                list[modifiedIndex] = item.copy(
                    downloadStateProvider = { download.status },
                    downloadProgressProvider = { download.progress },
                )
            }
            state.copy(items = newItems)
        }
    }

    fun downloadChapters(items: List<MangaUpdatesItem>, action: ChapterDownloadAction) {
        if (items.isEmpty()) return
        screenModelScope.launch {
            when (action) {
                ChapterDownloadAction.START -> {
                    downloadChapters(items)
                    if (items.any { it.downloadStateProvider() == MangaDownload.State.ERROR }) {
                        downloadManager.startDownloads()
                    }
                }

                ChapterDownloadAction.START_NOW -> {
                    val chapterId = items.singleOrNull()?.update?.chapterId ?: return@launch
                    startDownloadingNow(chapterId)
                }

                ChapterDownloadAction.CANCEL -> {
                    val chapterId = items.singleOrNull()?.update?.chapterId ?: return@launch
                    cancelDownload(chapterId)
                }

                ChapterDownloadAction.DELETE -> {
                    deleteChapters(items)
                }
            }
            toggleAllSelection(false)
        }
    }

    private fun startDownloadingNow(chapterId: Long) {
        downloadManager.startDownloadNow(chapterId)
    }

    private fun cancelDownload(chapterId: Long) {
        val activeDownload = downloadManager.getQueuedDownloadOrNull(chapterId) ?: return
        downloadManager.cancelQueuedDownloads(listOf(activeDownload))
        updateDownloadState(activeDownload.apply { status = MangaDownload.State.NOT_DOWNLOADED })
    }

    /**
     * Mark the selected updates list as read/unread.
     * @param updates the list of selected updates.
     * @param read whether to mark chapters as read or unread.
     */
    fun markUpdatesRead(updates: List<MangaUpdatesItem>, read: Boolean) {
        screenModelScope.launchIO {
            setReadStatus.await(
                read = read,
                chapters = updates
                    .mapNotNull { getChapter.await(it.update.chapterId) }
                    .toTypedArray(),
            )
        }
        toggleAllSelection(false)
    }

    /**
     * Bookmarks the given list of chapters.
     * @param updates the list of chapters to bookmark.
     */
    fun bookmarkUpdates(updates: List<MangaUpdatesItem>, bookmark: Boolean) {
        screenModelScope.launchIO {
            updates
                .filterNot { it.update.bookmark == bookmark }
                .map { ChapterUpdate(id = it.update.chapterId, bookmark = bookmark) }
                .let { updateChapter.awaitAll(it) }
        }
        toggleAllSelection(false)
    }

    /**
     * Downloads the given list of chapters with the manager.
     * @param updatesItem the list of chapters to download.
     */
    private fun downloadChapters(updatesItem: List<MangaUpdatesItem>) {
        screenModelScope.launchNonCancellable {
            val groupedUpdates = updatesItem.groupBy { it.update.mangaId }.values
            for (updates in groupedUpdates) {
                val mangaId = updates.first().update.mangaId
                val manga = getManga.await(mangaId) ?: continue
                // Don't download if source isn't available
                sourceManager.get(manga.source) ?: continue
                val chapters = updates.mapNotNull { getChapter.await(it.update.chapterId) }
                downloadManager.downloadChapters(manga, chapters)
            }
        }
    }

    /**
     * Delete selected chapters
     *
     * @param updatesItem list of chapters
     */
    fun deleteChapters(updatesItem: List<MangaUpdatesItem>) {
        screenModelScope.launchNonCancellable {
            updatesItem
                .groupBy { it.update.mangaId }
                .entries
                .forEach { (mangaId, updates) ->
                    val manga = getManga.await(mangaId) ?: return@forEach
                    val source = sourceManager.get(manga.source) ?: return@forEach
                    val chapters = updates.mapNotNull { getChapter.await(it.update.chapterId) }
                    downloadManager.deleteChapters(chapters, manga, source)
                }
        }
        toggleAllSelection(false)
    }

    fun showConfirmDeleteChapters(updatesItem: List<MangaUpdatesItem>) {
        setDialog(Dialog.DeleteConfirmation(updatesItem))
    }

    fun toggleSelection(
        item: MangaUpdatesItem,
        selected: Boolean,
        userSelected: Boolean = false,
        fromLongPress: Boolean = false,
    ) {
        mutableState.update { state ->
            val newItems = state.items.toMutableList().apply {
                val selectedIndex = indexOfFirst { it.update.chapterId == item.update.chapterId }
                if (selectedIndex < 0) return@apply

                val selectedItem = get(selectedIndex)
                if (selectedItem.selected == selected) return@apply

                val firstSelection = none { it.selected }
                set(selectedIndex, selectedItem.copy(selected = selected))
                selectedChapterIds.addOrRemove(item.update.chapterId, selected)

                if (selected && userSelected && fromLongPress) {
                    if (firstSelection) {
                        selectedPositions[0] = selectedIndex
                        selectedPositions[1] = selectedIndex
                    } else {
                        // Try to select the items in-between when possible
                        val range: IntRange
                        if (selectedIndex < selectedPositions[0]) {
                            range = selectedIndex + 1..<selectedPositions[0]
                            selectedPositions[0] = selectedIndex
                        } else if (selectedIndex > selectedPositions[1]) {
                            range = (selectedPositions[1] + 1)..<selectedIndex
                            selectedPositions[1] = selectedIndex
                        } else {
                            // Just select itself
                            range = IntRange.EMPTY
                        }

                        range.forEach {
                            val inbetweenItem = get(it)
                            if (!inbetweenItem.selected) {
                                selectedChapterIds.add(inbetweenItem.update.chapterId)
                                set(it, inbetweenItem.copy(selected = true))
                            }
                        }
                    }
                } else if (userSelected && !fromLongPress) {
                    if (!selected) {
                        if (selectedIndex == selectedPositions[0]) {
                            selectedPositions[0] = indexOfFirst { it.selected }
                        } else if (selectedIndex == selectedPositions[1]) {
                            selectedPositions[1] = indexOfLast { it.selected }
                        }
                    } else {
                        if (selectedIndex < selectedPositions[0]) {
                            selectedPositions[0] = selectedIndex
                        } else if (selectedIndex > selectedPositions[1]) {
                            selectedPositions[1] = selectedIndex
                        }
                    }
                }
            }
            state.copy(items = newItems.toPersistentList())
        }
    }

    fun toggleAllSelection(selected: Boolean) {
        mutableState.update { state ->
            val newItems = state.items.map {
                selectedChapterIds.addOrRemove(it.update.chapterId, selected)
                it.copy(selected = selected)
            }
            // Range anchors describe the surviving selection:
            // -1/-1 only when nothing is selected, so the next
            // long-press range starts from a real anchor.
            val selectedIndices = newItems.mapIndexedNotNull { index, item ->
                index.takeIf { item.selected }
            }
            selectedPositions[0] = selectedIndices.firstOrNull() ?: -1
            selectedPositions[1] = selectedIndices.lastOrNull() ?: -1
            state.copy(items = newItems.toPersistentList())
        }
    }

    fun invertSelection() {
        mutableState.update { state ->
            val newItems = state.items.map {
                selectedChapterIds.addOrRemove(it.update.chapterId, !it.selected)
                it.copy(selected = !it.selected)
            }
            // Anchors recompute from the inverted selection,
            // like the tier-prune path: stale -1/-1 anchors
            // would make the next long-press select the wrong
            // range (everything before the tapped row).
            val selectedIndices = newItems.mapIndexedNotNull { index, item ->
                index.takeIf { item.selected }
            }
            selectedPositions[0] = selectedIndices.firstOrNull() ?: -1
            selectedPositions[1] = selectedIndices.lastOrNull() ?: -1
            state.copy(items = newItems.toPersistentList())
        }
    }

    fun setDialog(dialog: Dialog?) {
        mutableState.update { it.copy(dialog = dialog) }
    }

    fun resetNewUpdatesCount() {
        libraryPreferences.newMangaUpdatesCount().set(0)
    }

    fun setDayFilter(filter: tachiyomi.domain.updates.UpdatesDayFilter) {
        mutableState.update { it.copy(dayFilter = filter) }
    }

    @Immutable
    data class State(
        val isLoading: Boolean = true,
        val items: PersistentList<MangaUpdatesItem> = persistentListOf(),
        val dialog: Dialog? = null,
        /** Hidden titles with fetch dates, for the scoped count. */
        val hiddenAdultTitleDates: List<Pair<Long, Long>> = emptyList(),
        /** Extension manager initialized; counts settle only then. */
        val extensionsReady: Boolean = false,
        val dayFilter: tachiyomi.domain.updates.UpdatesDayFilter =
            tachiyomi.domain.updates.UpdatesDayFilter.ALL,
    ) {
        val selected = items.filter { it.selected }
        val selectionMode = selected.isNotEmpty()

        /** Known-adult titles hidden inside the shown day scope. */
        val hiddenAdultCount: Int
            get() {
                val today = java.time.LocalDate.now()
                return hiddenAdultTitleDates
                    .filter { dayFilter.matches(it.second, today) }
                    .map { it.first }
                    .distinct()
                    .size
            }

        /** The day scope on screen holds no visible update. */
        val shownScopeEmpty: Boolean
            get() {
                val today = java.time.LocalDate.now()
                return items.none { dayFilter.matches(it.update.dateFetch, today) }
            }

        fun getUiModel(): List<MangaUpdatesUiModel> {
            val today = java.time.LocalDate.now()
            return items
                .filter { dayFilter.matches(it.update.dateFetch, today) }
                .map { MangaUpdatesUiModel.Item(it) }
                .insertSeparators { before, after ->
                    val beforeDate = before?.item?.update?.dateFetch?.toLocalDate()
                    val afterDate = after?.item?.update?.dateFetch?.toLocalDate()
                    when {
                        beforeDate != afterDate && afterDate != null -> MangaUpdatesUiModel.Header(afterDate)

                        // Return null to avoid adding a separator between two items.
                        else -> null
                    }
                }
        }
    }

    sealed interface Dialog {
        data class DeleteConfirmation(val toDelete: List<MangaUpdatesItem>) : Dialog
    }

    private data class UpdatesTierResult(
        val updates: List<MangaUpdatesWithRelations>,
        val visible: List<MangaUpdatesWithRelations>,
        val hiddenTitleDates: List<Pair<Long, Long>>,
        val extensionsReady: Boolean,
    )

    sealed interface Event {
        data object InternalError : Event
        data class LibraryUpdateTriggered(val started: Boolean) : Event
    }
}

@Immutable
data class MangaUpdatesItem(
    val update: MangaUpdatesWithRelations,
    val downloadStateProvider: () -> MangaDownload.State,
    val downloadProgressProvider: () -> Int,
    val selected: Boolean = false,
)

// Retry spacing grows 15s/30s/45s (90s cumulative), spanning
// the metadata service's 60s rate-limit cooldown.
private const val MAX_ADULT_RESOLUTION_RETRIES = 3
private const val ADULT_RESOLUTION_RETRY_DELAY_MS = 15_000L

// One final retry five quiet minutes after the chain
// exhausts, for screens that never emit again.
private const val FINAL_ADULT_RETRY_DELAY_MS = 5 * 60 * 1000L

// Bounded parallelism for prepare's entry-row re-reads.
private const val PREPARE_FETCH_PERMITS = 8

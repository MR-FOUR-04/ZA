package eu.kanade.tachiyomi.ui.history.anime

import android.app.Application
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Immutable
import cafe.adriel.voyager.core.model.StateScreenModel
import cafe.adriel.voyager.core.model.screenModelScope
import eu.kanade.core.util.insertSeparators
import eu.kanade.domain.entries.anime.interactor.UpdateAnime
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.domain.track.anime.interactor.AddAnimeTracks
import eu.kanade.presentation.history.anime.AnimeHistoryUiModel
import eu.kanade.tachiyomi.data.metadata.WorkMetadataService
import eu.kanade.tachiyomi.extension.anime.AnimeExtensionManager
import eu.kanade.tachiyomi.util.lang.toLocalDate
import eu.kanade.tachiyomi.util.system.activeNetworkState
import eu.kanade.tachiyomi.util.system.networkStateFlow
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import logcat.LogPriority
import mihon.domain.extension.manga.model.MangaContentWarning
import tachiyomi.core.common.preference.CheckboxState
import tachiyomi.core.common.preference.mapAsCheckboxState
import tachiyomi.core.common.util.lang.launchIO
import tachiyomi.core.common.util.lang.withIOContext
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.category.anime.interactor.GetAnimeCategories
import tachiyomi.domain.category.anime.interactor.SetAnimeCategories
import tachiyomi.domain.category.model.Category
import tachiyomi.domain.entries.anime.interactor.GetAnime
import tachiyomi.domain.entries.anime.interactor.GetDuplicateLibraryAnime
import tachiyomi.domain.entries.anime.model.Anime
import tachiyomi.domain.history.anime.interactor.GetAnimeHistory
import tachiyomi.domain.history.anime.interactor.GetNextEpisodes
import tachiyomi.domain.history.anime.interactor.RemoveAnimeHistory
import tachiyomi.domain.history.anime.model.AnimeHistoryWithRelations
import tachiyomi.domain.items.episode.model.Episode
import tachiyomi.domain.library.service.LibraryPreferences
import tachiyomi.domain.library.unified.UnifiedLibraryLogic
import tachiyomi.domain.source.anime.service.AnimeSourceManager
import tachiyomi.domain.work.AdultPolicy
import tachiyomi.source.local.entries.anime.LocalAnimeSource
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

class AnimeHistoryScreenModel(
    private val addTracks: AddAnimeTracks = Injekt.get(),
    private val getCategories: GetAnimeCategories = Injekt.get(),
    private val getDuplicateLibraryAnime: GetDuplicateLibraryAnime = Injekt.get(),
    private val getHistory: GetAnimeHistory = Injekt.get(),
    private val getAnime: GetAnime = Injekt.get(),
    private val getNextEpisodes: GetNextEpisodes = Injekt.get(),
    private val libraryPreferences: LibraryPreferences = Injekt.get(),
    private val removeHistory: RemoveAnimeHistory = Injekt.get(),
    private val setAnimeCategories: SetAnimeCategories = Injekt.get(),
    private val updateAnime: UpdateAnime = Injekt.get(),
    val snackbarHostState: SnackbarHostState = SnackbarHostState(),
    private val sourceManager: AnimeSourceManager = Injekt.get(),
    private val sourcePreferences: SourcePreferences = Injekt.get(),
    private val animeExtensionManager: AnimeExtensionManager = Injekt.get(),
    private val workMetadataService: WorkMetadataService = Injekt.get(),
    private val application: Application = Injekt.get(),
) : StateScreenModel<AnimeHistoryScreenModel.State>(State()) {

    /** Anime ids exact metadata marks 18+; guarded by [adultLock]. */
    private val adultAnimeIds = mutableSetOf<Long>()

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
     * [adultAnimeIds]. Only an explicit hentai/pornographic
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
    private val knownAnime = mutableMapOf<Long, Anime>()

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
    private var lastHistory: List<AnimeHistoryWithRelations> = emptyList()

    private val _events: Channel<Event> = Channel(Channel.UNLIMITED)
    val events: Flow<Event> = _events.receiveAsFlow()

    private val _query: MutableStateFlow<String?> = MutableStateFlow(null)
    val query: StateFlow<String?> = _query.asStateFlow()

    init {
        // Reconnect heals unresolved titles on its own: bounded
        // retries can exhaust while offline, and reconnecting
        // alone emits no list change to retry on.
        screenModelScope.launchIO {
            var wasOnline = application.activeNetworkState().isOnline
            application.networkStateFlow().collect { networkState ->
                val online = networkState.isOnline
                if (online && !wasOnline) {
                    resolveAdultInBackground(lastHistory)
                }
                wasOnline = online
            }
        }
        screenModelScope.launch {
            _query.collectLatest { query ->
                // Known-adult titles are filtered at the list
                // level, live on tier and extension-warning
                // changes — the same rule Library applies.
                combine(
                    // No distinctUntilChanged on this subscribe:
                    // relations equality excludes the AniList id
                    // and url, so a manual confirm would emit an
                    // equal list and never re-resolve. Every
                    // emission re-runs prepareAdultState instead,
                    // whose fingerprint cache skips settled
                    // lookups, and passes stay single-flight.
                    getHistory.subscribe(query ?: ""),
                    sourcePreferences.mangaContentTierChanges(),
                    animeExtensionManager.installedExtensionsFlow,
                    animeExtensionManager.isInitialized,
                    adultVersion,
                ) { history, tier, extensions, extensionsReady, _ ->
                    // An id-throwing source drops out of the
                    // map and reads as unknown provenance
                    // (visible unless explicit-tagged); the
                    // failure holds readiness down so the
                    // hidden-count notice waits for
                    // trustworthy warnings.
                    var anyIdFailure = false
                    val warningsBySource = extensions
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
                    prepareAdultState(history)
                    val (adultSnapshot, entryGenresSnapshot, metadataGenresSnapshot) =
                        synchronized(adultLock) {
                            Triple(
                                adultAnimeIds.toSet(),
                                entryGenresById.toMap(),
                                metadataGenresById.toMap(),
                            )
                        }
                    val visible = history.filter { item ->
                        val sourceId = item.coverData.sourceId
                        val warning = when {
                            sourceId == LocalAnimeSource.ID -> MangaContentWarning.SAFE

                            warningsBySource.containsKey(sourceId) -> warningsBySource[sourceId]

                            // Unknown/pre-init warning is not
                            // NSFW evidence: never false-hide.
                            else -> null
                        }
                        !UnifiedLibraryLogic.animeHiddenByTier(
                            warning = warning,
                            tier = tier,
                            entryGenres = entryGenresSnapshot[item.animeId],
                            metadataGenres = metadataGenresSnapshot[item.animeId],
                            metadataAdult = if (item.animeId in adultSnapshot) true else null,
                            // Snapshot verdicts only land at conf 3
                            // (or retained/persisted conf-3); absent
                            // is unknown and cannot hide.
                            metadataConfidence = if (
                                item.animeId in adultSnapshot ||
                                metadataGenresSnapshot.containsKey(item.animeId)
                            ) {
                                3
                            } else {
                                null
                            },
                        )
                    }
                    val hiddenCount = history.map { it.animeId }.toSet()
                        .count { animeId -> visible.none { it.animeId == animeId } }
                    HistoryTierResult(history, visible, hiddenCount, effectiveReady)
                }
                    .catch { error ->
                        logcat(LogPriority.ERROR, error)
                        _events.send(Event.InternalError)
                    }
                    .flowOn(Dispatchers.IO)
                    .collect { result ->
                        mutableState.update {
                            it.copy(
                                list = result.visible.toAnimeHistoryUiModels(),
                                hiddenAdultCount = result.hiddenCount,
                                extensionsReady = result.extensionsReady,
                            )
                        }
                        lastHistory = result.history
                        resolveAdultInBackground(result.history)
                    }
            }
        }
    }

    /**
     * Full identity fingerprint: AniList id, title, source,
     * url and the manual-match proof key, length-prefixed
     * so no field boundary can collide. A manual match
     * confirmed to the already-stored id changes only the
     * proof key, and still re-resolves in-session.
     */
    private fun animeFingerprint(anime: Anime): String {
        val proofKey = workMetadataService.manualMatchProofKey(
            title = anime.title,
            isAnime = true,
            anilistId = anime.anilistId,
            entrySourceId = anime.source,
            entryUrl = anime.url,
        )
        return "${anime.anilistId ?: 0}|${anime.title.length}:${anime.title}|" +
            "${anime.source}|${anime.url.length}:${anime.url}|" +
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
    private suspend fun prepareAdultState(history: List<AnimeHistoryWithRelations>) {
        val itemsById = history.distinctBy { it.animeId }.associateBy { it.animeId }
        synchronized(adultLock) {
            priorityIds.retainAll(itemsById.keys)
            knownAnime.keys.retainAll(itemsById.keys)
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
                            getAnime.await(item.animeId)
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
            val animeId = item.animeId
            if (fetched != null) {
                synchronized(adultLock) { knownAnime[animeId] = fetched }
            }
            val anime = fetched ?: synchronized(adultLock) { knownAnime[animeId] }
            if (anime == null) return@forEach
            // The entry's own genre tags are known before
            // publish, so an explicit-tagged title hides
            // below ALL without waiting for metadata, and a
            // mature/ecchi/adult-tagged one never does.
            synchronized(adultLock) {
                entryGenresById[animeId] = anime.genre.orEmpty()
            }
            val fingerprint = animeFingerprint(anime)
            val settled = synchronized(adultLock) {
                val attempted = attemptedAdultFingerprints[animeId]
                if (attempted != null && attempted != fingerprint) {
                    priorityIds += animeId
                }
                // A fingerprint that moved away from the
                // running pass's snapshot changed identity
                // after the pass took it — even with a
                // null attempted mark (a failed lookup),
                // and even when the pass already went
                // past this id. It joins the priority
                // set and expedites the pass instead of
                // waiting out its tail.
                val runningFingerprint = runningFingerprints[animeId]
                if (runningFingerprint != null &&
                    runningFingerprint != fingerprint &&
                    attempted != fingerprint
                ) {
                    priorityIds += animeId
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
                    isAnime = true,
                    entrySourceId = anime.source,
                    entryUrl = anime.url,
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
                val currentRow = knownAnime[animeId] ?: anime
                val currentFingerprint = animeFingerprint(currentRow)
                if (settledNonAdultFingerprints[animeId]
                        ?.contains(currentFingerprint) == true
                ) {
                    adultAnimeIds -= animeId
                    metadataGenresById.remove(animeId)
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
                                attemptedAdultFingerprints[animeId] == fingerprint &&
                                    !workMetadataService.persistedAdultVerdict(
                                        isAnime = true,
                                        entrySourceId = anime.source,
                                        entryUrl = anime.url,
                                        identityFingerprint = fingerprint,
                                    )
                                )
                        } else {
                            workMetadataService.persistedAdultVerdict(
                                isAnime = true,
                                entrySourceId = currentRow.source,
                                entryUrl = currentRow.url,
                                identityFingerprint = currentFingerprint,
                            )
                        }
                    if (currentPersistedAdult) {
                        adultAnimeIds += animeId
                    }
                }
            }
        }
        synchronized(adultLock) {
            // Prune the settled and attempted bookkeeping
            // to the current rows' fingerprints, like
            // priorityIds and knownAnime above: both stay
            // bounded by the current list instead of
            // growing with every identity flip of the
            // session. Pruning strands nothing — a title
            // whose entry leaves the view and returns
            // re-settles through the store seed in the
            // loop above (a persisted adult verdict
            // re-hides it; otherwise any retained flag
            // holds fail-closed) and the next pass
            // re-lands its verdict.
            val currentFingerprints = knownAnime.values
                .map { animeFingerprint(it) }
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
    private fun restartResolveForIdentityChange(animeId: Long): Nothing {
        synchronized(adultLock) {
            priorityIds += animeId
            resolveRestartRequested = true
            resolveQueued = true
        }
        throw CancellationException("History entry identity changed")
    }

    /**
     * Whether a landing's fingerprint no longer matches
     * the newest row prepare (or the pass's own
     * re-reads) has seen for this id. Judged inside the
     * mutation lock, so the check and the flag mutation
     * it gates are atomic against prepare. Caller must
     * hold [adultLock].
     */
    private fun landingDriftedLocked(animeId: Long, fingerprint: String): Boolean {
        val known = knownAnime[animeId] ?: return false
        return animeFingerprint(known) != fingerprint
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
        animeId: Long,
        knownRow: Anime?,
        persistedBefore: Boolean,
        restoreChanged: Boolean,
        fallbackSource: Long,
        fallbackUrl: String,
        fallbackFingerprint: String,
    ): Nothing {
        val knownFingerprint = knownRow?.let { animeFingerprint(it) }
        val persistedNow = knownRow != null &&
            knownFingerprint != null &&
            workMetadataService.persistedAdultVerdict(
                isAnime = true,
                entrySourceId = knownRow.source,
                entryUrl = knownRow.url,
                identityFingerprint = knownFingerprint,
            )
        var changed = restoreChanged
        if (persistedNow) {
            synchronized(adultLock) {
                if (adultAnimeIds.add(animeId)) changed = true
            }
        }
        if (persistedBefore || persistedNow) {
            synchronized(adultLock) {
                // The re-record below settles the current
                // identity adult again: it no longer proves
                // settled non-adult for prepare.
                settledNonAdultFingerprints[animeId]
                    ?.remove(knownFingerprint ?: fallbackFingerprint)
            }
            workMetadataService.recordSettledAdultVerdict(
                isAnime = true,
                entrySourceId = knownRow?.source ?: fallbackSource,
                entryUrl = knownRow?.url ?: fallbackUrl,
                identityFingerprint = knownFingerprint ?: fallbackFingerprint,
                isAdult = true,
            )
        }
        if (changed) {
            adultVersion.update { it + 1 }
        }
        restartResolveForIdentityChange(animeId)
    }

    /**
     * Resolves conf-3 18+ flags for history titles in the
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
    private fun resolveAdultInBackground(history: List<AnimeHistoryWithRelations>) {
        startResolvePass(history.map { it.animeId }.distinct(), attempt = 0, fresh = true)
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
                knownAnime[id]?.let { id to animeFingerprint(it) }
            }.toMap()
            ids.sortedBy { if (it in priorityIds) 0 else 1 }
        }
        val job = try {
            screenModelScope.launchIO {
                val failedIds = mutableListOf<Long>()
                orderedIds.forEach { animeId ->
                    // Attempted is marked only on a terminal
                    // metadata answer (Success or NoMatch). A
                    // Failure — offline cold start, a 429
                    // cooldown — leaves the id unattempted, so
                    // the retry chain, the next history emission or a
                    // reconnect retries it instead of burning
                    // the one attempt for the session.
                    val anime = try {
                        getAnime.await(animeId)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        null
                    }
                    if (anime == null) {
                        failedIds += animeId
                        return@forEach
                    }
                    synchronized(adultLock) { knownAnime[animeId] = anime }
                    val fingerprint = animeFingerprint(anime)
                    val alreadyAttempted = synchronized(adultLock) {
                        runningFingerprints = runningFingerprints + (animeId to fingerprint)
                        attemptedAdultFingerprints[animeId] == fingerprint
                    }
                    if (alreadyAttempted) return@forEach
                    val result = try {
                        workMetadataService.getMetadataResult(
                            title = anime.title,
                            isAnime = true,
                            anilistId = anime.anilistId,
                            entrySourceId = anime.source,
                            entryUrl = anime.url,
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
                        getAnime.await(animeId)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        null
                    }
                    if (current == null) {
                        // Gone or unreadable: publish nothing
                        // for it. A title still in the list
                        // retries through the failure chain.
                        if (lastHistory.any { it.animeId == animeId }) {
                            failedIds += animeId
                        }
                        return@forEach
                    }
                    synchronized(adultLock) { knownAnime[animeId] = current }
                    if (animeFingerprint(current) != fingerprint) {
                        restartResolveForIdentityChange(animeId)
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
                        animeId in adultAnimeIds
                    }
                    val persistedBefore = workMetadataService.persistedAdultVerdict(
                        isAnime = true,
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
                            failedIds += animeId
                        }
                    }
                    if (settled) {
                        workMetadataService.recordSettledAdultVerdict(
                            isAnime = true,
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
                            getAnime.await(animeId)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            null
                        }
                        val verifiedFingerprint = verified?.let { animeFingerprint(it) }
                        if (verifiedFingerprint != fingerprint) {
                            if (verified != null) {
                                synchronized(adultLock) {
                                    knownAnime[animeId] = verified
                                }
                            }
                            var restoreChanged = false
                            synchronized(adultLock) {
                                if ((
                                        retainedBefore ||
                                            persistedBefore ||
                                            adultAfterSettlement == true
                                        ) &&
                                    adultAnimeIds.add(animeId)
                                ) {
                                    restoreChanged = true
                                }
                                if (persistedBefore) {
                                    // The re-record below
                                    // settles this identity
                                    // adult again: it no
                                    // longer proves settled
                                    // non-adult for prepare.
                                    settledNonAdultFingerprints[animeId]
                                        ?.remove(
                                            verifiedFingerprint ?: fingerprint,
                                        )
                                }
                            }
                            if (persistedBefore) {
                                workMetadataService.recordSettledAdultVerdict(
                                    isAnime = true,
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
                            restartResolveForIdentityChange(animeId)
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
                    var driftedKnownRow: Anime? = null
                    synchronized(adultLock) {
                        if (landingDriftedLocked(animeId, fingerprint)) {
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
                            driftedKnownRow = knownAnime[animeId]
                            if ((
                                    retainedBefore ||
                                        persistedBefore ||
                                        adultAfterSettlement == true
                                    ) &&
                                adultAnimeIds.add(animeId)
                            ) {
                                landingChanged = true
                            }
                        } else {
                            when (result) {
                                is WorkMetadataService.MetadataResult.Success -> {
                                    attemptedAdultFingerprints[animeId] = fingerprint
                                    priorityIds -= animeId
                                    settledMetadataGenres?.let { genres ->
                                        val wasExplicit = AdultPolicy.hasExplicitTag(
                                            metadataGenresById[animeId],
                                        )
                                        metadataGenresById[animeId] = genres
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
                                        settledNonAdultFingerprints[animeId]
                                            ?.remove(fingerprint)
                                        if (adultAnimeIds.add(animeId)) {
                                            landingChanged = true
                                        }
                                    } else if (adultAfterSettlement == false) {
                                        settledNonAdultFingerprints
                                            .getOrPut(animeId) { mutableSetOf() } += fingerprint
                                        if (adultAnimeIds.remove(animeId)) {
                                            landingChanged = true
                                        }
                                    }
                                }

                                is WorkMetadataService.MetadataResult.NoMatch -> {
                                    attemptedAdultFingerprints[animeId] = fingerprint
                                    priorityIds -= animeId
                                    // No exact match for this
                                    // identity: a flag from a
                                    // previous identity is no
                                    // longer proven and must not
                                    // linger.
                                    settledNonAdultFingerprints
                                        .getOrPut(animeId) { mutableSetOf() } += fingerprint
                                    if (adultAnimeIds.remove(animeId)) {
                                        landingChanged = true
                                    }
                                    if (AdultPolicy.hasExplicitTag(
                                            metadataGenresById.remove(animeId),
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
                            animeId = animeId,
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
            if (rerun) resolveAdultInBackground(lastHistory)
        }
        if (restartOnPublish) job.cancel()
    }

    fun search(query: String?) {
        screenModelScope.launchIO {
            _query.emit(query)
        }
    }

    private fun List<AnimeHistoryWithRelations>.toAnimeHistoryUiModels(): List<AnimeHistoryUiModel> {
        return map { AnimeHistoryUiModel.Item(it) }
            .insertSeparators { before, after ->
                val beforeDate = before?.item?.seenAt?.time?.toLocalDate()
                val afterDate = after?.item?.seenAt?.time?.toLocalDate()
                when {
                    beforeDate != afterDate && afterDate != null -> AnimeHistoryUiModel.Header(afterDate)

                    // Return null to avoid adding a separator between two items.
                    else -> null
                }
            }
    }

    suspend fun getNextEpisode(): Episode? {
        return withIOContext { getNextEpisodes.await(onlyUnseen = false).firstOrNull() }
    }

    fun getNextEpisodeForAnime(animeId: Long, episodeId: Long) {
        screenModelScope.launchIO {
            sendNextEpisodeEvent(getNextEpisodes.await(animeId, episodeId, onlyUnseen = false))
        }
    }

    private suspend fun sendNextEpisodeEvent(episodes: List<Episode>) {
        val episode = episodes.firstOrNull()
        _events.send(Event.OpenEpisode(episode))
    }

    fun removeFromHistory(history: AnimeHistoryWithRelations) {
        screenModelScope.launchIO {
            removeHistory.await(history)
        }
    }

    fun removeAllFromHistory(animeId: Long) {
        screenModelScope.launchIO {
            removeHistory.await(animeId)
        }
    }

    fun removeAllHistory() {
        screenModelScope.launchIO {
            val result = removeHistory.awaitAll()
            if (!result) return@launchIO
            _events.send(Event.HistoryCleared)
        }
    }

    fun setDialog(dialog: Dialog?) {
        mutableState.update { it.copy(dialog = dialog) }
    }

    /**
     * Get user categories.
     *
     * @return List of categories, not including the default category
     */
    suspend fun getCategories(): List<Category> {
        return getCategories.await().filterNot { it.isSystemCategory }
    }

    private fun moveAnimeToCategory(animeId: Long, categories: Category?) {
        val categoryIds = listOfNotNull(categories).map { it.id }
        moveAnimeToCategory(animeId, categoryIds)
    }

    private fun moveAnimeToCategory(animeId: Long, categoryIds: List<Long>) {
        screenModelScope.launchIO {
            setAnimeCategories.await(animeId, categoryIds)
        }
    }

    fun moveAnimeToCategoriesAndAddToLibrary(anime: Anime, categories: List<Long>) {
        moveAnimeToCategory(anime.id, categories)
        if (anime.favorite) return

        screenModelScope.launchIO {
            updateAnime.awaitUpdateFavorite(anime.id, true)
        }
    }

    private suspend fun getAnimeCategoryIds(anime: Anime): List<Long> {
        return getCategories.await(anime.id)
            .map { it.id }
    }

    fun addFavorite(animeId: Long) {
        screenModelScope.launchIO {
            val anime = getAnime.await(animeId) ?: return@launchIO

            val duplicate = getDuplicateLibraryAnime.await(anime).getOrNull(0)
            if (duplicate != null) {
                mutableState.update { it.copy(dialog = Dialog.DuplicateAnime(anime, duplicate)) }
                return@launchIO
            }

            addFavorite(anime)
        }
    }

    fun addFavorite(anime: Anime) {
        screenModelScope.launchIO {
            // Move to default category if applicable
            val categories = getCategories()
            val defaultCategoryId = libraryPreferences.defaultAnimeCategory().get().toLong()
            val defaultCategory = categories.find { it.id == defaultCategoryId }

            when {
                // Default category set
                defaultCategory != null -> {
                    val result = updateAnime.awaitUpdateFavorite(anime.id, true)
                    if (!result) return@launchIO
                    moveAnimeToCategory(anime.id, defaultCategory)
                }

                // Automatic 'Default' or no categories
                defaultCategoryId == 0L || categories.isEmpty() -> {
                    val result = updateAnime.awaitUpdateFavorite(anime.id, true)
                    if (!result) return@launchIO
                    moveAnimeToCategory(anime.id, null)
                }

                // Choose a category
                else -> showChangeCategoryDialog(anime)
            }

            // Sync with tracking services if applicable
            addTracks.bindEnhancedTrackers(anime, sourceManager.getOrStub(anime.source))
        }
    }

    fun showMigrateDialog(currentAnime: Anime, duplicate: Anime) {
        mutableState.update { currentState ->
            currentState.copy(dialog = Dialog.Migrate(newAnime = currentAnime, oldAnime = duplicate))
        }
    }

    fun showChangeCategoryDialog(anime: Anime) {
        screenModelScope.launch {
            val categories = getCategories()
            val selection = getAnimeCategoryIds(anime)
            mutableState.update { currentState ->
                currentState.copy(
                    dialog = Dialog.ChangeCategory(
                        anime = anime,
                        initialSelection = categories.mapAsCheckboxState { it.id in selection }.toImmutableList(),
                    ),
                )
            }
        }
    }

    @Immutable
    data class State(
        val searchQuery: String? = null,
        val list: List<AnimeHistoryUiModel>? = null,
        val dialog: Dialog? = null,
        /** Known-adult titles the content tier is hiding. */
        val hiddenAdultCount: Int = 0,
        /** Extension manager initialized; counts settle only then. */
        val extensionsReady: Boolean = false,
    )

    sealed interface Dialog {
        data object DeleteAll : Dialog
        data class Delete(val history: AnimeHistoryWithRelations) : Dialog
        data class DuplicateAnime(val anime: Anime, val duplicate: Anime) : Dialog
        data class ChangeCategory(
            val anime: Anime,
            val initialSelection: ImmutableList<CheckboxState<Category>>,
        ) : Dialog
        data class Migrate(val newAnime: Anime, val oldAnime: Anime) : Dialog
    }

    private data class HistoryTierResult(
        val history: List<AnimeHistoryWithRelations>,
        val visible: List<AnimeHistoryWithRelations>,
        val hiddenCount: Int,
        val extensionsReady: Boolean,
    )

    sealed interface Event {
        data class OpenEpisode(val episode: Episode?) : Event
        data object InternalError : Event
        data object HistoryCleared : Event
    }
}

// Retry spacing grows 15s/30s/45s (90s cumulative), spanning
// the metadata service's 60s rate-limit cooldown.
private const val MAX_ADULT_RESOLUTION_RETRIES = 3
private const val ADULT_RESOLUTION_RETRY_DELAY_MS = 15_000L

// One final retry five quiet minutes after the chain
// exhausts, for screens that never emit again.
private const val FINAL_ADULT_RETRY_DELAY_MS = 5 * 60 * 1000L

// Bounded parallelism for prepare's entry-row re-reads.
private const val PREPARE_FETCH_PERMITS = 8

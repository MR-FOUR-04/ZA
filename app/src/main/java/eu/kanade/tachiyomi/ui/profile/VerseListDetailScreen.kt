package eu.kanade.tachiyomi.ui.profile

import android.app.Application
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.CollectionsBookmark
import androidx.compose.material.icons.outlined.FilterAlt
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cafe.adriel.voyager.core.model.ScreenModel
import cafe.adriel.voyager.core.model.rememberScreenModel
import cafe.adriel.voyager.core.model.screenModelScope
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import coil3.compose.AsyncImage
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.theme.VerseCover
import eu.kanade.presentation.theme.VerseRadius
import eu.kanade.presentation.theme.VerseSpacing
import eu.kanade.presentation.theme.components.EmptyState
import eu.kanade.presentation.theme.components.ErrorState
import eu.kanade.presentation.theme.components.VersePrimaryButton
import eu.kanade.presentation.theme.components.VerseSecondaryButton
import eu.kanade.presentation.theme.verseGoldTextColor
import eu.kanade.presentation.theme.verseShimmer
import eu.kanade.presentation.util.Screen
import eu.kanade.presentation.work.workTypeLabel
import eu.kanade.tachiyomi.data.backend.VerseSocialRepository
import eu.kanade.tachiyomi.data.metadata.WorkMetadataService
import eu.kanade.tachiyomi.ui.browse.unified.UnifiedSearchScreen
import eu.kanade.tachiyomi.ui.entries.anime.AnimeScreen
import eu.kanade.tachiyomi.ui.entries.manga.MangaScreen
import eu.kanade.tachiyomi.ui.work.WorkDetailsScreen
import eu.kanade.tachiyomi.util.system.activeNetworkState
import eu.kanade.tachiyomi.util.system.networkStateFlow
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import logcat.LogPriority
import mihon.domain.extension.manga.model.MangaContentTier
import tachiyomi.core.common.util.lang.launchIO
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.backend.model.SyncLibraryEntry
import tachiyomi.domain.backend.model.VerseListItem
import tachiyomi.domain.backend.model.VerseWorkKey
import tachiyomi.domain.entries.anime.interactor.GetAnime
import tachiyomi.domain.entries.anime.interactor.GetLibraryAnime
import tachiyomi.domain.entries.manga.interactor.GetLibraryManga
import tachiyomi.domain.entries.manga.interactor.GetManga
import tachiyomi.domain.work.model.WorkType
import tachiyomi.i18n.MR
import tachiyomi.i18n.verse_cancel
import tachiyomi.i18n.verse_discover_change_content_setting
import tachiyomi.i18n.verse_library_identifying
import tachiyomi.i18n.verse_library_tier_hidden_count
import tachiyomi.i18n.verse_library_tier_hidden_one
import tachiyomi.i18n.verse_list_add_check_failed
import tachiyomi.i18n.verse_list_add_failed
import tachiyomi.i18n.verse_list_add_hidden_by_tier
import tachiyomi.i18n.verse_list_add_titles
import tachiyomi.i18n.verse_list_already_added
import tachiyomi.i18n.verse_list_candidates_failed
import tachiyomi.i18n.verse_list_candidates_loading
import tachiyomi.i18n.verse_list_no_candidates
import tachiyomi.i18n.verse_list_not_found
import tachiyomi.i18n.verse_profile_back
import tachiyomi.i18n.verse_profile_list_empty_sentence
import tachiyomi.i18n.verse_profile_list_error_sentence
import tachiyomi.i18n.verse_profile_retry
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.components.material.TextButton
import tachiyomi.presentation.core.i18n.stringResource
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.util.concurrent.atomic.AtomicInteger

data class VerseListDetailItem(
    val item: VerseListItem,
    val coverUrl: String?,
    val type: WorkType,
    val score: Int?,
    /** Library entry id when this list item is in the library. */
    val libraryMangaId: Long? = null,
    val libraryAnimeId: Long? = null,
    /**
     * Provider 18+ flag from exact metadata, carried into the work
     * page's navigation gate. Unknown fails closed.
     */
    val isAdult: Boolean = true,
)

data class VerseListDetailUiState(
    val isLoading: Boolean = true,
    val hasError: Boolean = false,
    val notFound: Boolean = false,
    val title: String = "",
    val items: List<VerseListDetailItem> = emptyList(),
    val candidates: List<VerseListCandidate> = emptyList(),
    val candidatesLoading: Boolean = true,
    val candidatesError: Boolean = false,
    val isAdding: Boolean = false,
    val addError: Boolean = false,
    /** Add refused: the title could not be checked right now. */
    val addCheckFailed: Boolean = false,
    /** Add refused: the content tier hides this title now. */
    val addHiddenByTier: Boolean = false,
    /** The last add landed; the dialog closes on it. */
    val addSucceeded: Boolean = false,
    /** Known-adult list items the content tier is hiding here. */
    val hiddenAdultCount: Int = 0,
    /**
     * Items hidden only while their identity is being
     * re-checked after drifting mid-lookup: rendered as
     * checking placeholders, never counted as proven
     * adult and never silently dropped.
     */
    val checkingCount: Int = 0,
    /** Known-adult add-candidates the tier hides; dialog-scoped. */
    val candidatesHiddenCount: Int = 0,
    /** Extension managers initialized; counts settle only then. */
    val extensionsReady: Boolean = false,
)

/** An entry row re-read at add time, judged instead of the snapshot. */
private data class FreshEntryIdentity(
    val title: String,
    val anilistId: Long?,
    val sourceId: Long,
    val url: String,
)

/** One list item's tier resolution inside a load. */
private data class ItemResolution(
    val detailItem: VerseListDetailItem?,
    val unresolved: Boolean,
    /** Hidden with settled-adult proof; drives the count. */
    val countedHidden: Boolean,
    /** Hidden only by drift fail-closed; renders as checking. */
    val checkingPlaceholder: Boolean,
)

/** A library title that can be added to this list. */
data class VerseListCandidate(
    val title: String,
    val isAnime: Boolean,
    val type: WorkType,
    val anilistId: Long?,
    val coverUrl: String?,
    val alreadyInList: Boolean,
    /** Library entry identity, for rank-2 manual-match proof. */
    val entrySourceId: Long? = null,
    val entryUrl: String? = null,
    /** Library entry id, so the add can re-read the row fresh. */
    val entryId: Long? = null,
    /**
     * Full identity fingerprint at candidate-build time.
     * The add re-reads the entry row and judges the fresh
     * identity, so this snapshot only covers an entry that
     * can no longer be read.
     */
    val identityFingerprint: String = "",
)

class VerseListDetailScreenModel(
    private val listId: String,
    private val socialRepository: VerseSocialRepository = Injekt.get(),
    private val workMetadataService: WorkMetadataService = Injekt.get(),
    private val getLibraryManga: GetLibraryManga = Injekt.get(),
    private val getLibraryAnime: GetLibraryAnime = Injekt.get(),
    private val getManga: GetManga = Injekt.get(),
    private val getAnime: GetAnime = Injekt.get(),
    private val sourcePreferences: eu.kanade.domain.source.service.SourcePreferences =
        Injekt.get(),
    private val mangaExtensionManager: eu.kanade.tachiyomi.extension.manga.MangaExtensionManager = Injekt.get(),
    private val animeExtensionManager: eu.kanade.tachiyomi.extension.anime.AnimeExtensionManager = Injekt.get(),
    private val application: Application = Injekt.get(),
) : ScreenModel {

    private val _state = MutableStateFlow(VerseListDetailUiState())
    val state: StateFlow<VerseListDetailUiState> = _state.asStateFlow()

    @Volatile
    private var loadJob: kotlinx.coroutines.Job? = null

    /** Bounded retries for items whose metadata lookup failed. */
    @Volatile
    private var unresolvedRetryJob: kotlinx.coroutines.Job? = null

    /** Bounded retries for candidates whose lookup failed. */
    @Volatile
    private var candidatesRetryJob: kotlinx.coroutines.Job? = null

    /**
     * Candidates publish token: every load and every candidates
     * retry claims a new generation, and a candidates pass may
     * publish only while its generation is still current. A
     * pass that started under an older tier can therefore
     * never resurrect candidates the new tier hides.
     */
    private val candidatesGeneration = AtomicInteger(0)

    /**
     * Load publish token: every load claims a new
     * generation, and settled verdicts record only while
     * their load is still current.
     */
    private val loadGeneration = AtomicInteger(0)

    /** Debounces library-driven reloads. */
    private var libraryReloadJob: kotlinx.coroutines.Job? = null

    /**
     * Identity fingerprint of the library the last load
     * judged. A change — a title added, re-identified, or
     * a manual match confirmed — reloads the list, so
     * returning from the work page never shows a title the
     * confirm just proved adult.
     */
    @Volatile
    private var lastLibraryFingerprint: String? = null

    init {
        load()
        screenModelScope.launchIO {
            combine(
                getLibraryManga.subscribe(),
                getLibraryAnime.subscribe(),
            ) { libraryManga, libraryAnime ->
                libraryFingerprint(libraryManga, libraryAnime)
            }.catch { e ->
                logcat(LogPriority.ERROR, e) { "List detail library collector failed" }
            }.collect { fingerprint ->
                try {
                    val previous = lastLibraryFingerprint
                    lastLibraryFingerprint = fingerprint
                    if (previous != null && previous != fingerprint) {
                        scheduleLibraryReload()
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    logcat(LogPriority.ERROR, e) { "List detail library emission handling failed" }
                }
            }
        }
        // The tier filter is live: lowering the tier (or an
        // extension warning flipping) reloads the filtered
        // items and candidates at once.
        screenModelScope.launchIO {
            sourcePreferences.mangaContentTierChanges().drop(1)
                .catch { e -> logcat(LogPriority.ERROR, e) { "List detail tier collector failed" } }
                .collect {
                    try {
                        load()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        logcat(LogPriority.ERROR, e) { "List detail tier emission handling failed" }
                    }
                }
        }
        screenModelScope.launchIO {
            mangaExtensionManager.installedExtensionsFlow.drop(1)
                .catch { e -> logcat(LogPriority.ERROR, e) { "List detail manga-extensions collector failed" } }
                .collect {
                    try {
                        load()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        logcat(LogPriority.ERROR, e) { "List detail manga-extensions emission handling failed" }
                    }
                }
        }
        screenModelScope.launchIO {
            animeExtensionManager.installedExtensionsFlow.drop(1)
                .catch { e -> logcat(LogPriority.ERROR, e) { "List detail anime-extensions collector failed" } }
                .collect {
                    try {
                        load()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        logcat(LogPriority.ERROR, e) { "List detail anime-extensions emission handling failed" }
                    }
                }
        }
        // Reconnect heals unresolved items and candidates on
        // its own: bounded retries can exhaust while offline,
        // and reconnecting alone triggers no reload.
        screenModelScope.launchIO {
            var wasOnline = application.activeNetworkState().isOnline
            application.networkStateFlow()
                .catch { e -> logcat(LogPriority.ERROR, e) { "List detail network collector failed" } }
                .collect { networkState ->
                    try {
                        val online = networkState.isOnline
                        if (online && !wasOnline) load()
                        wasOnline = online
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        logcat(LogPriority.ERROR, e) { "List detail network emission handling failed" }
                    }
                }
        }
    }

    private fun tierSnapshot(): VerseListTierSnapshot {
        return verseListTierSnapshot(
            sourcePreferences = sourcePreferences,
            mangaExtensionManager = mangaExtensionManager,
            animeExtensionManager = animeExtensionManager,
        )
    }

    /**
     * Full identity fingerprint of one entry: AniList id,
     * title, source, url and manual-match proof,
     * length-prefixed like Library's. A manual match
     * confirmed to the already-stored id changes only the
     * proof key.
     */
    private fun identityFingerprint(
        title: String,
        isAnime: Boolean,
        anilistId: Long?,
        entrySourceId: Long?,
        entryUrl: String?,
    ): String {
        val proofKey = workMetadataService.manualMatchProofKey(
            title = title,
            isAnime = isAnime,
            anilistId = anilistId,
            entrySourceId = entrySourceId,
            entryUrl = entryUrl,
        )
        val url = entryUrl.orEmpty()
        return "${anilistId ?: 0}|${title.length}:$title|" +
            "${entrySourceId ?: 0}|${url.length}:$url|" +
            "${proofKey.length}:$proofKey"
    }

    /** The library fingerprint the reload collector judges. */
    private fun libraryFingerprint(
        libraryManga: List<tachiyomi.domain.library.manga.LibraryManga>,
        libraryAnime: List<tachiyomi.domain.library.anime.LibraryAnime>,
    ): String {
        return buildString {
            libraryManga.distinctBy { it.manga.id }.forEach { entry ->
                val item = entry.manga
                append("m${item.id}|")
                append(
                    identityFingerprint(
                        title = item.title,
                        isAnime = false,
                        anilistId = item.anilistId,
                        entrySourceId = item.source,
                        entryUrl = item.url,
                    ),
                )
                append(';')
            }
            libraryAnime.distinctBy { it.anime.id }.forEach { entry ->
                val item = entry.anime
                append("a${item.id}|")
                append(
                    identityFingerprint(
                        title = item.title,
                        isAnime = true,
                        anilistId = item.anilistId,
                        entrySourceId = item.source,
                        entryUrl = item.url,
                    ),
                )
                append(';')
            }
        }
    }

    /** Library-driven reload, debounced against write bursts. */
    private fun scheduleLibraryReload() {
        libraryReloadJob?.cancel()
        libraryReloadJob = screenModelScope.launchIO {
            try {
                delay(LIBRARY_RELOAD_DEBOUNCE_MS)
                load()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logcat(LogPriority.ERROR, e) { "List detail library reload failed" }
            }
        }
    }

    /**
     * The adult flag a resolution may publish: a settled
     * answer (conf-3 Success, NoMatch) stands on its own
     * and is recorded; a guarded match or a failure keeps
     * a persisted adult verdict in force until settlement.
     * Recording is skipped when the proof drifted during
     * the lookup or the caller's generation is no longer
     * current — the reload those events triggered settles
     * the new identity instead. A drifted verdict also
     * publishes fail-closed (persisted verdict, else
     * adult) until that recompute settles: the stale
     * answer must never publish the new identity visible.
     * The add-time re-check opts out of the fail-closed
     * publish flag ([failClosedOnDrift] false) so its
     * refusal wording stays the uncheckable one.
     * Returns the flag to judge by, whether the item
     * counts as unresolved, and whether an adult verdict
     * is settled for the current identity (this lookup's
     * conf-3 answer, or a persisted record under the
     * current fingerprint) — the hidden counts name only
     * settled-adult titles, so a drifted title stays
     * unrendered but uncounted until it settles.
     */
    private fun settledAdultFlag(
        result: WorkMetadataService.MetadataResult,
        isAnime: Boolean,
        entrySourceId: Long?,
        entryUrl: String?,
        fingerprintBefore: String,
        fingerprintAfter: String,
        generationCurrent: () -> Boolean,
        failClosedOnDrift: Boolean = true,
    ): Triple<Boolean?, Boolean, Boolean> {
        val exactMetadata = (
            result as?
                WorkMetadataService.MetadataResult.Success
            )
            ?.metadata
            ?.takeIf { it.matchConfidence == 3 }
        val settled = exactMetadata != null ||
            result is WorkMetadataService.MetadataResult.NoMatch
        val drifted = fingerprintAfter != fingerprintBefore
        if (settled &&
            !drifted &&
            entrySourceId != null &&
            entryUrl != null &&
            generationCurrent()
        ) {
            workMetadataService.recordSettledAdultVerdict(
                isAnime = isAnime,
                entrySourceId = entrySourceId,
                entryUrl = entryUrl,
                identityFingerprint = fingerprintAfter,
                isAdult = exactMetadata?.isAdult,
            )
        }
        // Decision (fail-closed by design): an
        // unreadable verdict store reads as adult here,
        // so a corrupt store over-hides until each
        // title's verdict settles again.
        val persistedAdult = if (
            entrySourceId != null &&
            entryUrl != null &&
            workMetadataService.persistedAdultVerdict(
                isAnime = isAnime,
                entrySourceId = entrySourceId,
                entryUrl = entryUrl,
                identityFingerprint = fingerprintAfter,
            )
        ) {
            true
        } else {
            null
        }
        val unresolved = drifted ||
            result is WorkMetadataService.MetadataResult.Failure
        val flag = when {
            drifted && failClosedOnDrift -> persistedAdult ?: true
            settled -> exactMetadata?.isAdult
            else -> persistedAdult
        }
        val settledAdultProof = !drifted &&
            (exactMetadata?.isAdult == true || persistedAdult == true)
        return Triple(flag, unresolved, settledAdultProof)
    }

    fun retry() {
        _state.update { it.copy(isLoading = true, hasError = false, notFound = false) }
        load()
    }

    /**
     * Retries only the add-titles candidates after a load
     * failure. The retry claims a fresh candidates generation
     * inside [loadCandidates], so a tier change or load that
     * lands while it runs drops its publish instead of
     * resurrecting candidates the new tier hides.
     */
    fun retryCandidates() {
        _state.update { it.copy(candidatesLoading = true, candidatesError = false) }
        val itemsSnapshot = _state.value.items
        screenModelScope.launchIO {
            try {
                loadCandidates(itemsSnapshot)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logcat(LogPriority.ERROR, e) { "List detail candidates retry failed" }
                _state.update { it.copy(candidatesLoading = false, candidatesError = true) }
            }
        }
    }

    fun consumeAddError() {
        _state.update { it.copy(addError = false) }
    }

    fun consumeAddCheckFailed() {
        _state.update { it.copy(addCheckFailed = false) }
    }

    fun consumeAddHiddenByTier() {
        _state.update { it.copy(addHiddenByTier = false) }
    }

    fun consumeAddSucceeded() {
        _state.update { it.copy(addSucceeded = false) }
    }

    /** Clears inline add refusals when the dialog closes. */
    fun consumeAddRefusals() {
        _state.update { it.copy(addError = false, addCheckFailed = false) }
    }

    private fun load(attempt: Int = 0) {
        // A fresh load (open, tier change, reconnect, manual
        // retry) supersedes scheduled unresolved retries.
        if (attempt == 0) {
            unresolvedRetryJob?.cancel()
            candidatesRetryJob?.cancel()
        }
        // Invalidate any in-flight candidates pass at once: its
        // publish belongs to the previous load's tier.
        candidatesGeneration.incrementAndGet()
        val generation = loadGeneration.incrementAndGet()
        loadJob?.cancel()
        loadJob = screenModelScope.launchIO {
            try {
                loadInternal(generation, attempt)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logcat(LogPriority.ERROR, e) { "List detail load failed" }
                _state.update { state ->
                    if (loadGeneration.get() == generation) {
                        state.copy(isLoading = false, hasError = true)
                    } else {
                        state
                    }
                }
            }
        }
    }

    private suspend fun loadInternal(generation: Int, attempt: Int) {
        val listsResult = socialRepository.myListsResult()
        // Publish only while current, mirroring the
        // candidates guard: a tier change or reload
        // that claimed a newer generation owns the
        // state now, and this pass's tier snapshot is
        // stale. Cancellation alone cannot promise
        // this — a pass between suspension points
        // still publishes.
        if (loadGeneration.get() != generation) return
        if (listsResult.isFailure) {
            // The generation check lives inside the
            // update, so check and publish are atomic:
            // a load that claimed a newer generation
            // between a check and its publish can no
            // longer be overwritten by this pass.
            _state.update { state ->
                if (loadGeneration.get() == generation) {
                    state.copy(isLoading = false, hasError = true)
                } else {
                    state
                }
            }
            return
        }
        val list = listsResult.getOrNull()?.firstOrNull { it.list.id == listId }
        if (list == null) {
            // The load worked; the list is gone. Offer Back, not
            // an endless Retry.
            _state.update { state ->
                if (loadGeneration.get() == generation) {
                    state.copy(isLoading = false, notFound = true)
                } else {
                    state
                }
            }
            return
        }
        // Library entries resolve first: a list item that is
        // in the library opens that entry itself. Matching is
        // by AniList id, or by a title only one library entry
        // carries — never a guess between lookalikes.
        val libraryManga = try {
            getLibraryManga.await().distinctBy { it.manga.id }
        } catch (_: Exception) {
            emptyList()
        }
        val libraryAnime = try {
            getLibraryAnime.await().distinctBy { it.anime.id }
        } catch (_: Exception) {
            emptyList()
        }
        // One tier snapshot for the whole load: every item
        // is judged by the same tier and warning set, and
        // the tier collectors restart the load on change.
        val snapshot = tierSnapshot()
        // Covers come from AniList metadata (cached by the
        // service), fetched in parallel; items without a match
        // keep a plain placeholder tile.
        val items = coroutineScope {
            list.items.map { item ->
                async {
                    val isAnime = item.type == SyncLibraryEntry.TYPE_ANIME
                    val libraryMangaId = if (isAnime) {
                        null
                    } else {
                        verseListLibraryMangaIdOf(item, libraryManga.map { it.manga })
                    }
                    val libraryAnimeId = if (isAnime) {
                        verseListLibraryAnimeIdOf(item, libraryAnime.map { it.anime })
                    } else {
                        null
                    }
                    // A list item that is in the library loads
                    // metadata as that entry, so manual-match
                    // badges use the identity proof, not the
                    // weaker title-only one.
                    val libraryEntry = libraryManga
                        .firstOrNull { it.manga.id == libraryMangaId }?.manga
                    val libraryAnimeEntry = libraryAnime
                        .firstOrNull { it.anime.id == libraryAnimeId }?.anime
                    val entrySourceId = libraryEntry?.source
                        ?: libraryAnimeEntry?.source
                    val entryUrl = libraryEntry?.url ?: libraryAnimeEntry?.url
                    // A library-matched item is judged as
                    // its entry row — entry title, entry
                    // AniList id, source, url and proof —
                    // so its fingerprint is byte-identical
                    // to Library's and a verdict either
                    // surface records seeds the other. An
                    // unmatched item keeps its own
                    // backend identity.
                    val identityTitle = libraryEntry?.title
                        ?: libraryAnimeEntry?.title ?: item.title
                    val identityAnilistId = when {
                        libraryEntry != null -> libraryEntry.anilistId
                        libraryAnimeEntry != null -> libraryAnimeEntry.anilistId
                        else -> item.anilistId
                    }
                    val fingerprintBefore = identityFingerprint(
                        title = identityTitle,
                        isAnime = isAnime,
                        anilistId = identityAnilistId,
                        entrySourceId = entrySourceId,
                        entryUrl = entryUrl,
                    )
                    val result = try {
                        workMetadataService.getMetadataResult(
                            title = identityTitle,
                            isAnime = isAnime,
                            anilistId = identityAnilistId,
                            entrySourceId = entrySourceId,
                            entryUrl = entryUrl,
                        )
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        WorkMetadataService.MetadataResult.Failure()
                    }
                    // Failure is not NoMatch: the item stays
                    // unresolved and the bounded retries below
                    // re-check it, so an offline list open
                    // cannot leave a known-adult title visible
                    // for the whole session. A persisted adult
                    // verdict holds the title hidden until the
                    // answer settles, and settled verdicts are
                    // recorded for the next cold start.
                    val fingerprintAfter = identityFingerprint(
                        title = identityTitle,
                        isAnime = isAnime,
                        anilistId = identityAnilistId,
                        entrySourceId = entrySourceId,
                        entryUrl = entryUrl,
                    )
                    val (metadataAdult, unresolved, settledAdultProof) =
                        settledAdultFlag(
                            result = result,
                            isAnime = isAnime,
                            entrySourceId = entrySourceId,
                            entryUrl = entryUrl,
                            fingerprintBefore = fingerprintBefore,
                            fingerprintAfter = fingerprintAfter,
                            generationCurrent = {
                                loadGeneration.get() == generation
                            },
                        )
                    // Only exact identity may dress a list item: a
                    // guarded match keeps the honest placeholder
                    // instead of a neighboring work's cover.
                    val exactMetadata = (
                        result as?
                            WorkMetadataService.MetadataResult.Success
                        )
                        ?.metadata
                        ?.takeIf { it.matchConfidence == 3 }
                    val hidden = if (isAnime) {
                        verseListAnimeHidden(
                            snapshot,
                            libraryAnimeEntry?.source,
                            metadataAdult,
                        )
                    } else {
                        verseListMangaHidden(
                            snapshot,
                            libraryEntry?.source,
                            metadataAdult,
                        )
                    }
                    val detailItem = if (hidden) {
                        null
                    } else {
                        VerseListDetailItem(
                            item = item,
                            coverUrl = exactMetadata?.coverUrl,
                            type = exactMetadata?.type
                                ?: if (isAnime) WorkType.ANIME else WorkType.MANGA,
                            score = exactMetadata?.averageScore,
                            libraryMangaId = libraryMangaId,
                            libraryAnimeId = libraryAnimeId,
                            isAdult = exactMetadata?.isAdult ?: true,
                        )
                    }
                    // The hidden count names only
                    // settled-adult titles (source
                    // warning, or a verdict settled for
                    // the current identity); a drifted
                    // title stays unrendered but
                    // uncounted until it settles.
                    val sourceHidden = if (isAnime) {
                        verseListAnimeHidden(
                            snapshot,
                            libraryAnimeEntry?.source,
                            null,
                        )
                    } else {
                        verseListMangaHidden(
                            snapshot,
                            libraryEntry?.source,
                            null,
                        )
                    }
                    val countedHidden = hidden &&
                        (sourceHidden || settledAdultProof)
                    // Hidden only by the drift fail-closed
                    // rule (the source itself does not
                    // hide it): the grid renders a
                    // checking placeholder for it instead
                    // of dropping it silently.
                    val checkingPlaceholder = hidden &&
                        fingerprintAfter != fingerprintBefore &&
                        !sourceHidden
                    ItemResolution(
                        detailItem = detailItem,
                        unresolved = unresolved,
                        countedHidden = countedHidden,
                        checkingPlaceholder = checkingPlaceholder,
                    )
                }
            }.awaitAll()
        }
        val visibleItems = items.mapNotNull { it.detailItem }
        val unresolvedCount = items.count { it.unresolved }
        val countedHiddenCount = items.count { it.countedHidden }
        val checkingCount = items.count { it.checkingPlaceholder }
        // Same generation guard for the items publish
        // (and the retry/candidates it triggers): a
        // superseded pass must not publish items
        // judged by the previous tier. The check runs
        // inside the update so check and publish are
        // atomic; the update lambda's last invocation
        // is the one that lands, so [published]
        // reflects the landed state.
        var published = false
        _state.update { state ->
            if (loadGeneration.get() == generation) {
                published = true
                state.copy(
                    isLoading = false,
                    hasError = false,
                    notFound = false,
                    title = list.list.title,
                    items = visibleItems,
                    hiddenAdultCount = countedHiddenCount,
                    checkingCount = checkingCount,
                    extensionsReady = snapshot.extensionsReady,
                )
            } else {
                published = false
                state
            }
        }
        if (!published) return
        if (unresolvedCount > 0) scheduleUnresolvedRetry(attempt)
        loadCandidates(visibleItems)
    }

    /**
     * Bounded retry for items whose metadata lookup failed:
     * reconnect and tier changes reload too, but a quiet
     * screen must not wait for one. Spacing grows (15s, 30s,
     * 45s; 90s cumulative) so the chain spans the metadata
     * service's 60s rate-limit cooldown, and one final retry
     * follows five quiet minutes after the chain exhausts.
     */
    private fun scheduleUnresolvedRetry(attempt: Int) {
        if (attempt > MAX_UNRESOLVED_RETRIES) return
        unresolvedRetryJob = screenModelScope.launchIO {
            try {
                unresolvedRetry(attempt)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logcat(LogPriority.ERROR, e) { "List detail unresolved retry failed" }
            }
        }
    }

    private suspend fun unresolvedRetry(attempt: Int) {
        if (attempt < MAX_UNRESOLVED_RETRIES) {
            delay(UNRESOLVED_RETRY_DELAY_MS * (attempt + 1))
            load(attempt + 1)
        } else if (attempt == MAX_UNRESOLVED_RETRIES) {
            // One final retry after five quiet minutes:
            // a double rate-limit can exhaust the chain
            // on a list that never reloads again. A
            // fresh load cancels this job and supersedes
            // it; if the final retry still fails, the
            // next trigger owns the heal.
            delay(FINAL_UNRESOLVED_RETRY_DELAY_MS)
            load(FINAL_UNRESOLVED_ATTEMPT)
        }
    }

    private suspend fun loadCandidates(
        items: List<VerseListDetailItem>,
        attempt: Int = 0,
    ) {
        // Claim the newest generation: only this pass may
        // publish candidates until another load or retry
        // claims the next one.
        val generation = candidatesGeneration.incrementAndGet()
        _state.update { state ->
            if (candidatesGeneration.get() == generation) {
                state.copy(candidatesLoading = true, candidatesError = false)
            } else {
                state
            }
        }
        // Matched by entry identity (AniList id / backend work key),
        // never by raw title: two different works can share a title.
        // Both key forms count on both sides: an item stored under
        // its title key still matches a candidate that carries an
        // AniList id, and the other way around.
        val inListAnilistIds = items.mapNotNull { it.item.anilistId?.takeIf { id -> id > 0 } }.toSet()
        val inListWorkKeys = items.flatMap { detailItem ->
            val item = detailItem.item
            buildList {
                if (item.workKey.isNotBlank()) add(item.workKey)
                add(VerseWorkKey.forWork(null, item.title, item.type))
                item.anilistId?.takeIf { it > 0 }?.let { anilistId ->
                    add(VerseWorkKey.forWork(anilistId, item.title, item.type))
                }
            }
        }.toSet()
        fun alreadyInList(anilistId: Long?, title: String, isAnime: Boolean): Boolean {
            if (anilistId != null && anilistId in inListAnilistIds) return true
            val type = if (isAnime) {
                SyncLibraryEntry.TYPE_ANIME
            } else {
                SyncLibraryEntry.TYPE_MANGA
            }
            if (VerseWorkKey.forWork(null, title, type) in inListWorkKeys) return true
            return anilistId != null &&
                VerseWorkKey.forWork(anilistId, title, type) in inListWorkKeys
        }
        var candidatesHiddenCount = 0
        // Lookups run in parallel; the unresolved count is
        // guarded so no failure is lost to a race.
        val candidatesUnresolvedLock = Any()
        var candidatesUnresolvedCount = 0
        val candidates = try {
            val snapshot = tierSnapshot()
            val mangaCandidates = coroutineScope {
                getLibraryManga.await().distinctBy { it.manga.id }.map { entry ->
                    async {
                        val fingerprintBefore = identityFingerprint(
                            title = entry.manga.title,
                            isAnime = false,
                            anilistId = entry.manga.anilistId,
                            entrySourceId = entry.manga.source,
                            entryUrl = entry.manga.url,
                        )
                        val result = try {
                            workMetadataService.getMetadataResult(
                                title = entry.manga.title,
                                isAnime = false,
                                anilistId = entry.manga.anilistId,
                                entrySourceId = entry.manga.source,
                                entryUrl = entry.manga.url,
                            )
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            WorkMetadataService.MetadataResult.Failure()
                        }
                        val fingerprintAfter = identityFingerprint(
                            title = entry.manga.title,
                            isAnime = false,
                            anilistId = entry.manga.anilistId,
                            entrySourceId = entry.manga.source,
                            entryUrl = entry.manga.url,
                        )
                        val (metadataAdult, unresolved, settledAdultProof) =
                            settledAdultFlag(
                                result = result,
                                isAnime = false,
                                entrySourceId = entry.manga.source,
                                entryUrl = entry.manga.url,
                                fingerprintBefore = fingerprintBefore,
                                fingerprintAfter = fingerprintAfter,
                                generationCurrent = {
                                    candidatesGeneration.get() == generation
                                },
                            )
                        if (unresolved) {
                            synchronized(candidatesUnresolvedLock) {
                                candidatesUnresolvedCount += 1
                            }
                        }
                        // Only exact identity may label a candidate:
                        // a guarded match keeps the plain Manga word
                        // instead of a neighboring work's type.
                        val exactMetadata = (
                            result as?
                                WorkMetadataService.MetadataResult.Success
                            )
                            ?.metadata
                            ?.takeIf { it.matchConfidence == 3 }
                        val exactType = exactMetadata?.type
                        // Counted hidden only with
                        // settled-adult proof (source
                        // warning, or a verdict settled for
                        // the current identity); a drifted
                        // candidate stays unrendered but
                        // uncounted until it settles.
                        val countedHidden =
                            verseListMangaHidden(snapshot, entry.manga.source, metadataAdult) &&
                                (
                                    verseListMangaHidden(
                                        snapshot,
                                        entry.manga.source,
                                        null,
                                    ) ||
                                        settledAdultProof
                                    )
                        val candidate = if (
                            verseListMangaHidden(snapshot, entry.manga.source, metadataAdult)
                        ) {
                            null
                        } else {
                            VerseListCandidate(
                                title = entry.manga.title,
                                isAnime = false,
                                type = when (exactType) {
                                    WorkType.ANIME, WorkType.OTHER, null -> WorkType.MANGA
                                    else -> exactType
                                },
                                anilistId = entry.manga.anilistId,
                                coverUrl = entry.manga.thumbnailUrl,
                                alreadyInList = alreadyInList(
                                    entry.manga.anilistId,
                                    entry.manga.title,
                                    isAnime = false,
                                ),
                                entrySourceId = entry.manga.source,
                                entryUrl = entry.manga.url,
                                entryId = entry.manga.id,
                                identityFingerprint = fingerprintAfter,
                            )
                        }
                        candidate to countedHidden
                    }
                }.awaitAll().also { all ->
                    candidatesHiddenCount += all.count { it.second }
                }.mapNotNull { it.first }
            }
            val animeCandidates = coroutineScope {
                getLibraryAnime.await().distinctBy { it.anime.id }.map { entry ->
                    async {
                        val fingerprintBefore = identityFingerprint(
                            title = entry.anime.title,
                            isAnime = true,
                            anilistId = entry.anime.anilistId,
                            entrySourceId = entry.anime.source,
                            entryUrl = entry.anime.url,
                        )
                        val result = try {
                            workMetadataService.getMetadataResult(
                                title = entry.anime.title,
                                isAnime = true,
                                anilistId = entry.anime.anilistId,
                                entrySourceId = entry.anime.source,
                                entryUrl = entry.anime.url,
                            )
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            WorkMetadataService.MetadataResult.Failure()
                        }
                        val fingerprintAfter = identityFingerprint(
                            title = entry.anime.title,
                            isAnime = true,
                            anilistId = entry.anime.anilistId,
                            entrySourceId = entry.anime.source,
                            entryUrl = entry.anime.url,
                        )
                        val (metadataAdult, unresolved, settledAdultProof) =
                            settledAdultFlag(
                                result = result,
                                isAnime = true,
                                entrySourceId = entry.anime.source,
                                entryUrl = entry.anime.url,
                                fingerprintBefore = fingerprintBefore,
                                fingerprintAfter = fingerprintAfter,
                                generationCurrent = {
                                    candidatesGeneration.get() == generation
                                },
                            )
                        if (unresolved) {
                            synchronized(candidatesUnresolvedLock) {
                                candidatesUnresolvedCount += 1
                            }
                        }
                        // Counted hidden only with
                        // settled-adult proof, mirroring
                        // the manga side.
                        val countedHidden =
                            verseListAnimeHidden(snapshot, entry.anime.source, metadataAdult) &&
                                (
                                    verseListAnimeHidden(
                                        snapshot,
                                        entry.anime.source,
                                        null,
                                    ) ||
                                        settledAdultProof
                                    )
                        val candidate = if (
                            verseListAnimeHidden(snapshot, entry.anime.source, metadataAdult)
                        ) {
                            null
                        } else {
                            VerseListCandidate(
                                title = entry.anime.title,
                                isAnime = true,
                                type = WorkType.ANIME,
                                anilistId = entry.anime.anilistId,
                                coverUrl = entry.anime.thumbnailUrl,
                                alreadyInList = alreadyInList(
                                    entry.anime.anilistId,
                                    entry.anime.title,
                                    isAnime = true,
                                ),
                                entrySourceId = entry.anime.source,
                                entryUrl = entry.anime.url,
                                entryId = entry.anime.id,
                                identityFingerprint = fingerprintAfter,
                            )
                        }
                        candidate to countedHidden
                    }
                }.awaitAll().also { all ->
                    candidatesHiddenCount += all.count { it.second }
                }.mapNotNull { it.first }
            }
            (mangaCandidates + animeCandidates)
                .sortedBy { candidate -> candidate.title.lowercase() }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // A failed load says so; it never poses as an empty library.
            _state.update { state ->
                if (candidatesGeneration.get() == generation) {
                    state.copy(candidatesLoading = false, candidatesError = true)
                } else {
                    state
                }
            }
            return
        }
        // Publish only while current: a tier change or load
        // that claimed a newer generation owns the candidates
        // now, and this pass's tier snapshot is stale. The
        // generation check runs inside the update so check
        // and publish are atomic. The list screen's hidden
        // count covers list items only; candidates carry
        // their own count for the dialog, so a title in
        // both is never counted twice.
        var published = false
        _state.update { state ->
            if (candidatesGeneration.get() == generation) {
                published = true
                state.copy(
                    candidates = candidates,
                    candidatesLoading = false,
                    candidatesError = false,
                    candidatesHiddenCount = candidatesHiddenCount,
                )
            } else {
                published = false
                state
            }
        }
        if (!published) return
        // Unresolved candidates heal without reopening the
        // dialog: bounded retries re-run this pass on the
        // same cooldown-spanning spacing, and a reconnect
        // reloads everything.
        if (candidatesUnresolvedCount > 0) {
            candidatesRetryJob = screenModelScope.launchIO {
                when {
                    attempt < MAX_UNRESOLVED_RETRIES -> {
                        delay(UNRESOLVED_RETRY_DELAY_MS * (attempt + 1))
                        if (candidatesGeneration.get() == generation) {
                            loadCandidates(_state.value.items, attempt + 1)
                        }
                    }

                    attempt == MAX_UNRESOLVED_RETRIES -> {
                        // One final retry after five quiet
                        // minutes, like the items chain.
                        delay(FINAL_UNRESOLVED_RETRY_DELAY_MS)
                        if (candidatesGeneration.get() == generation) {
                            loadCandidates(_state.value.items, FINAL_UNRESOLVED_ATTEMPT)
                        }
                    }
                }
            }
        }
    }

    fun addCandidate(candidate: VerseListCandidate) {
        if (_state.value.isAdding || candidate.alreadyInList) return
        _state.update {
            it.copy(
                isAdding = true,
                addError = false,
                addCheckFailed = false,
                addHiddenByTier = false,
                addSucceeded = false,
            )
        }
        screenModelScope.launchIO {
            // An AniList id is written into the list only when this
            // load revalidates it exact (service Success at confidence
            // 3) under a non-drifted identity. A stored library id
            // from an older fuzzy rule, a guarded match, or a result
            // whose identity drifted during its lookup adds the
            // title with no id instead of pinning the wrong work
            // into the user's list.
            // The entry row is re-read at add time: a manual
            // confirm landing between the candidate build and
            // this tap can write a new stored id (or title),
            // and the lookup, its retry and the pin must all
            // answer for the identity the entry has now —
            // never the build-time snapshot, whose lookup
            // could pin the pre-confirm work. The id pins
            // only from a result that did not drift against
            // the fresh row; a still-drifted retry adds the
            // entry unpinned (by its work key, metadata
            // resolving later) instead of pinning a stale
            // identity's id. A settled verdict records for
            // cold starts, and a persisted adult verdict
            // holds until the answer settles.
            suspend fun readFreshIdentity(): FreshEntryIdentity? {
                val entryId = candidate.entryId ?: return null
                return if (candidate.isAnime) {
                    val anime = try {
                        getAnime.await(entryId)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        null
                    }
                    anime?.takeIf { it.favorite }?.let {
                        FreshEntryIdentity(
                            title = it.title,
                            anilistId = it.anilistId,
                            sourceId = it.source,
                            url = it.url,
                        )
                    }
                } else {
                    val manga = try {
                        getManga.await(entryId)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        null
                    }
                    manga?.takeIf { it.favorite }?.let {
                        FreshEntryIdentity(
                            title = it.title,
                            anilistId = it.anilistId,
                            sourceId = it.source,
                            url = it.url,
                        )
                    }
                }
            }
            suspend fun lookup(
                identity: FreshEntryIdentity,
            ): WorkMetadataService.MetadataResult {
                return try {
                    workMetadataService.getMetadataResult(
                        title = identity.title,
                        isAnime = candidate.isAnime,
                        anilistId = identity.anilistId,
                        entrySourceId = identity.sourceId,
                        entryUrl = identity.url,
                    )
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    WorkMetadataService.MetadataResult.Failure()
                }
            }
            fun fingerprintOf(identity: FreshEntryIdentity): String {
                return identityFingerprint(
                    title = identity.title,
                    isAnime = candidate.isAnime,
                    anilistId = identity.anilistId,
                    entrySourceId = identity.sourceId,
                    entryUrl = identity.url,
                )
            }
            val initialIdentity = readFreshIdentity()
            var identity: FreshEntryIdentity? = initialIdentity
            var metadataResult: WorkMetadataService.MetadataResult =
                WorkMetadataService.MetadataResult.Failure()
            var fingerprintBefore: String = candidate.identityFingerprint
            var fingerprintAfter: String = identityFingerprint(
                title = candidate.title,
                isAnime = candidate.isAnime,
                anilistId = candidate.anilistId,
                entrySourceId = candidate.entrySourceId,
                entryUrl = candidate.entryUrl,
            )

            // The entry left the library or cannot be
            // read: uncheckable. No lookup runs on the
            // stale snapshot; the refusal below names
            // it, and at ALL the title adds unpinned.
            fun markGone() {
                metadataResult = WorkMetadataService.MetadataResult.Failure()
                fingerprintBefore = candidate.identityFingerprint
                fingerprintAfter = identityFingerprint(
                    title = candidate.title,
                    isAnime = candidate.isAnime,
                    anilistId = candidate.anilistId,
                    entrySourceId = candidate.entrySourceId,
                    entryUrl = candidate.entryUrl,
                )
                identity = null
            }
            if (initialIdentity == null) {
                markGone()
            } else {
                var fresh = initialIdentity
                fingerprintBefore = fingerprintOf(fresh)
                metadataResult = lookup(fresh)
                fingerprintAfter = fingerprintOf(fresh)
                if (fingerprintAfter != fingerprintBefore) {
                    // The proof moved during the lookup:
                    // re-read the row, then retry once
                    // against the identity it has now. A
                    // null re-read means the entry left
                    // the library (or became unreadable)
                    // between the tap and the retry: gone,
                    // so no lookup runs on the stale
                    // identity and the refusal below
                    // answers for it.
                    val reread = readFreshIdentity()
                    if (reread == null) {
                        markGone()
                    } else {
                        fresh = reread
                        fingerprintBefore = fingerprintOf(fresh)
                        metadataResult = lookup(fresh)
                        fingerprintAfter = fingerprintOf(fresh)
                        identity = fresh
                    }
                }
            }
            val drifted = fingerprintAfter != fingerprintBefore
            val exactMetadata = (
                metadataResult as?
                    WorkMetadataService.MetadataResult.Success
                )
                ?.metadata
                ?.takeIf { it.matchConfidence == 3 }
            val confidentAnilistId = if (drifted) null else exactMetadata?.anilistId
            val judgedSourceId = identity?.sourceId ?: candidate.entrySourceId
            val judgedUrl = identity?.url ?: candidate.entryUrl
            val judgedTitle = identity?.title ?: candidate.title
            val (metadataAdult, unresolved, _) = settledAdultFlag(
                result = metadataResult,
                isAnime = candidate.isAnime,
                entrySourceId = judgedSourceId,
                entryUrl = judgedUrl,
                fingerprintBefore = fingerprintBefore,
                fingerprintAfter = fingerprintAfter,
                generationCurrent = { true },
                // Add-time behavior is unchanged: a drifted
                // candidate is refused as uncheckable below,
                // not renamed tier-hidden by the publish
                // fail-closed flag.
                failClosedOnDrift = false,
            )
            val snapshot = tierSnapshot()
            // Tier re-check at add time, on a fresh snapshot:
            // the candidate list may predate a tier lowering,
            // and a title the tier now hides is refused and
            // refreshed away instead of written into the list.
            // A proven-hidden title is refused by name first;
            // only an unproven one falls through to the
            // cause-neutral refusal below.
            val hiddenNow = if (candidate.isAnime) {
                verseListAnimeHidden(snapshot, judgedSourceId, metadataAdult)
            } else {
                verseListMangaHidden(snapshot, judgedSourceId, metadataAdult)
            }
            if (hiddenNow) {
                // Refused by name, never silently: the screen
                // says the content setting hides this title
                // (with Change setting as the way forward),
                // and the refresh drops it from the candidates.
                _state.update { it.copy(isAdding = false, addHiddenByTier = true) }
                load()
                return@launchIO
            }
            // Fail closed on an unproven title: when the
            // lookup failed or the identity drifted, the
            // source alone cannot prove the title is not
            // known-adult below ALL, so the add is refused
            // with an honest, cause-neutral message instead
            // of writing a possibly-adult title into the
            // list. The dialog stays open on this refusal, so
            // the same title retries in place once the lookup
            // answers. At ALL nothing is hidden, so the check
            // cannot block.
            if (unresolved && snapshot.tier != MangaContentTier.ALL) {
                _state.update { it.copy(isAdding = false, addCheckFailed = true) }
                load()
                return@launchIO
            }
            // Accepted residual: the tier snapshot above
            // predates this network call, so a tier
            // lowering inside the call's window can still
            // write the title to the backend list. Every
            // rendering surface hides it under the new
            // tier, and the reload after the add
            // re-filters it, so the window never shows
            // the title below ALL.
            val ok = socialRepository.addToList(
                listId = listId,
                title = judgedTitle,
                isAnime = candidate.isAnime,
                anilistId = confidentAnilistId,
            )
            // Success closes the dialog; a backend failure
            // keeps it open with the refusal inline, so the
            // add can be retried without reopening anything.
            _state.update {
                it.copy(isAdding = false, addError = !ok, addSucceeded = ok)
            }
            if (ok) load()
        }
    }
}

/**
 * One of the user's lists as a covers grid. Tapping a cover opens the
 * work page; Add titles picks from the library. Removing items needs
 * a backend endpoint that does not exist yet, so no remove control
 * is shown until it does.
 */
class VerseListDetailScreen(
    private val listId: String,
    private val listTitle: String,
) : Screen() {

    @androidx.compose.foundation.ExperimentalFoundationApi
    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        val screenModel = rememberScreenModel { VerseListDetailScreenModel(listId) }
        val state by screenModel.state.collectAsState()
        val snackbarHostState = remember { SnackbarHostState() }
        val snackbarScope = rememberCoroutineScope()
        var showAddDialog by remember { mutableStateOf(false) }
        var showTierDialog by androidx.compose.runtime.saveable.rememberSaveable {
            mutableStateOf(false)
        }
        val addFailedText = stringResource(MR.strings.verse_list_add_failed)
        val addCheckFailedText = stringResource(MR.strings.verse_list_add_check_failed)
        val addHiddenText = stringResource(MR.strings.verse_list_add_hidden_by_tier)
        val changeSettingText = stringResource(
            MR.strings.verse_discover_change_content_setting,
        )

        // A landed add closes the dialog; the refreshed list
        // behind it already shows the title.
        LaunchedEffect(state.addSucceeded) {
            if (state.addSucceeded) {
                showAddDialog = false
                screenModel.consumeAddSucceeded()
            }
        }

        // Tier-hidden refusal: named in a snackbar with the
        // way forward, never a silent close. The refusal is
        // consumed before the snackbar shows (in the
        // composition scope, so consuming cannot cancel the
        // snackbar itself), so a second refusal re-fires
        // instead of merging into the first one's state.
        LaunchedEffect(state.addHiddenByTier, showAddDialog) {
            if (state.addHiddenByTier) {
                showAddDialog = false
                screenModel.consumeAddHiddenByTier()
                snackbarScope.launch {
                    val result = snackbarHostState.showSnackbar(
                        message = addHiddenText,
                        actionLabel = changeSettingText,
                        duration = SnackbarDuration.Long,
                    )
                    if (result == SnackbarResult.ActionPerformed) {
                        showTierDialog = true
                    }
                }
            }
        }

        // Check and backend refusals render inline in the
        // open dialog (the row itself is the retry). The
        // snackbar is only the fallback for a dialog
        // dismissed while the check was still running, and
        // consumes first for the same re-fire reason.
        LaunchedEffect(state.addError, showAddDialog) {
            if (state.addError && !showAddDialog) {
                screenModel.consumeAddError()
                snackbarScope.launch {
                    snackbarHostState.showSnackbar(addFailedText)
                }
            }
        }

        LaunchedEffect(state.addCheckFailed, showAddDialog) {
            if (state.addCheckFailed && !showAddDialog) {
                screenModel.consumeAddCheckFailed()
                snackbarScope.launch {
                    snackbarHostState.showSnackbar(addCheckFailedText)
                }
            }
        }

        Scaffold(
            topBar = { scrollBehavior ->
                AppBar(
                    navigateUp = navigator::pop,
                    title = state.title.ifBlank { listTitle },
                    scrollBehavior = scrollBehavior,
                )
            },
            bottomBar = {
                // The empty state carries its own Add action; the
                // bottom bar stays away so the screen keeps exactly
                // one primary. The bar insets itself for the
                // navigation bar (the Scaffold pins it to the
                // physical bottom), or the sole Add action sits
                // under the system nav bar on 3-button devices.
                if (!state.isLoading &&
                    !state.hasError &&
                    !state.notFound &&
                    (state.items.isNotEmpty() || state.checkingCount > 0)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .windowInsetsPadding(WindowInsets.navigationBars)
                            .padding(
                                horizontal = VerseSpacing.screen,
                                vertical = VerseSpacing.md,
                            ),
                    ) {
                        VersePrimaryButton(
                            text = stringResource(MR.strings.verse_list_add_titles),
                            icon = Icons.Outlined.Add,
                            onClick = { showAddDialog = true },
                            enabled = !state.isAdding,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            },
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        ) { paddingValues ->
            when {
                state.isLoading ||
                    (
                        state.items.isEmpty() &&
                            state.hiddenAdultCount > 0 &&
                            !state.extensionsReady
                        ) -> {
                    // Pre-init the hidden count spikes against
                    // fail-closed warnings: skeleton, not a
                    // wrong count or a false "list empty".
                    LazyVerticalGrid(
                        columns = GridCells.Adaptive(110.dp),
                        contentPadding = PaddingValues(VerseSpacing.screen),
                        horizontalArrangement = Arrangement.spacedBy(VerseSpacing.coverGap),
                        verticalArrangement = Arrangement.spacedBy(VerseSpacing.lg),
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(paddingValues),
                        userScrollEnabled = false,
                    ) {
                        items(9) {
                            Column {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .aspectRatio(VerseCover.ASPECT_RATIO)
                                        .clip(RoundedCornerShape(VerseRadius.cover))
                                        .verseShimmer(),
                                )
                                Spacer(modifier = Modifier.height(VerseSpacing.sm))
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth(0.85f)
                                        .height(12.dp)
                                        .clip(RoundedCornerShape(4.dp))
                                        .verseShimmer(),
                                )
                            }
                        }
                    }
                }

                state.notFound -> {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(paddingValues),
                        contentAlignment = Alignment.Center,
                    ) {
                        EmptyState(
                            message = stringResource(MR.strings.verse_list_not_found),
                            actionLabel = stringResource(MR.strings.verse_profile_back),
                            onAction = navigator::pop,
                            icon = Icons.Outlined.CollectionsBookmark,
                        )
                    }
                }

                state.hasError -> {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(paddingValues),
                        contentAlignment = Alignment.Center,
                    ) {
                        ErrorState(
                            message = stringResource(
                                MR.strings.verse_profile_list_error_sentence,
                            ),
                            onRetry = screenModel::retry,
                            retryLabel = stringResource(MR.strings.verse_profile_retry),
                        )
                    }
                }

                state.items.isEmpty() && state.checkingCount == 0 -> {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(paddingValues),
                    ) {
                        Box(
                            modifier = Modifier.weight(1f),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (state.hiddenAdultCount > 0 && state.extensionsReady) {
                                // Every title in this list is
                                // tier-hidden: the tier state
                                // leads (Change setting first),
                                // Add titles stays secondary —
                                // never a generic "list empty".
                                ListTierHiddenState(
                                    hiddenCount = state.hiddenAdultCount,
                                    onChangeSetting = { showTierDialog = true },
                                    onAddTitles = { showAddDialog = true },
                                )
                            } else {
                                EmptyState(
                                    message = stringResource(
                                        MR.strings.verse_profile_list_empty_sentence,
                                    ),
                                    actionLabel = stringResource(
                                        MR.strings.verse_list_add_titles,
                                    ),
                                    onAction = { showAddDialog = true },
                                    icon = Icons.Outlined.CollectionsBookmark,
                                )
                            }
                        }
                    }
                }

                else -> {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(paddingValues),
                    ) {
                        eu.kanade.tachiyomi.ui.library.unified.VerseTierHiddenNotice(
                            hiddenCount = state.hiddenAdultCount,
                            onChangeSetting = { showTierDialog = true },
                            modifier = Modifier.padding(
                                horizontal = VerseSpacing.screen,
                                vertical = VerseSpacing.sm,
                            ),
                            extensionsReady = state.extensionsReady,
                        )
                        LazyVerticalGrid(
                            columns = GridCells.Adaptive(110.dp),
                            contentPadding = PaddingValues(VerseSpacing.screen),
                            horizontalArrangement = Arrangement.spacedBy(VerseSpacing.coverGap),
                            verticalArrangement = Arrangement.spacedBy(VerseSpacing.lg),
                            modifier = Modifier.weight(1f),
                        ) {
                            itemsIndexed(
                                items = state.items,
                                key = { index, detailItem -> "${detailItem.item.workKey}#$index" },
                            ) { _, detailItem ->
                                Column(
                                    modifier = Modifier
                                        .semantics {
                                            contentDescription = detailItem.item.title
                                        }
                                        .clickable(
                                            onClick = {
                                                // Library items open their entry;
                                                // backend items open the work
                                                // page only with a real AniList
                                                // id, else the title is found
                                                // in the user's sources.
                                                // WorkDetails is never reached
                                                // without an id.
                                                val anilistId = detailItem.item.anilistId
                                                val libraryMangaId = detailItem.libraryMangaId
                                                val libraryAnimeId = detailItem.libraryAnimeId
                                                when {
                                                    libraryMangaId != null ->
                                                        navigator.push(
                                                            MangaScreen(libraryMangaId),
                                                        )

                                                    libraryAnimeId != null ->
                                                        navigator.push(
                                                            AnimeScreen(libraryAnimeId),
                                                        )

                                                    anilistId != null && anilistId > 0 ->
                                                        navigator.push(
                                                            WorkDetailsScreen(
                                                                anilistId = anilistId,
                                                                title = detailItem.item.title,
                                                                type = detailItem.type,
                                                                coverUrl = detailItem.coverUrl,
                                                                navIsAdult = detailItem.isAdult,
                                                            ),
                                                        )

                                                    else -> navigator.push(
                                                        UnifiedSearchScreen(
                                                            initialQuery = detailItem.item.title,
                                                            highlightTitles = listOf(
                                                                detailItem.item.title,
                                                            ),
                                                            autoOpenSingleExact = true,
                                                        ),
                                                    )
                                                }
                                            },
                                        ),
                                ) {
                                    if (detailItem.coverUrl != null) {
                                        AsyncImage(
                                            model = detailItem.coverUrl,
                                            contentDescription = detailItem.item.title,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .aspectRatio(VerseCover.ASPECT_RATIO)
                                                .clip(RoundedCornerShape(VerseRadius.cover)),
                                        )
                                    } else {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .aspectRatio(VerseCover.ASPECT_RATIO)
                                                .clip(RoundedCornerShape(VerseRadius.cover))
                                                .background(
                                                    MaterialTheme.colorScheme.surfaceContainerHigh,
                                                ),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Text(
                                                text = detailItem.item.title.take(1).uppercase(),
                                                style = MaterialTheme.typography.headlineMedium,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                    }
                                    Text(
                                        text = detailItem.item.title,
                                        style = MaterialTheme.typography.bodyMedium,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier
                                            .padding(top = VerseSpacing.sm)
                                            .heightIn(min = 40.dp),
                                    )
                                    WorkMetadataLine(
                                        type = detailItem.type,
                                        score = detailItem.score,
                                    )
                                }
                            }
                            // Titles still being checked after
                            // an identity drift keep their
                            // place as cover skeletons: no
                            // title shows until the re-check
                            // settles, and the title is never
                            // silently missing.
                            items(state.checkingCount) {
                                CheckingPlaceholderTile()
                            }
                        }
                    }
                }
            }
        }

        if (showTierDialog) {
            eu.kanade.tachiyomi.ui.sources.ContentTierDialog(
                onDismiss = { showTierDialog = false },
            )
        }

        if (showAddDialog) {
            AddToListDialog(
                candidates = state.candidates,
                candidatesLoading = state.candidatesLoading,
                candidatesError = state.candidatesError,
                candidatesHiddenCount = state.candidatesHiddenCount,
                extensionsReady = state.extensionsReady,
                isAdding = state.isAdding,
                addCheckFailed = state.addCheckFailed,
                addError = state.addError,
                onRetryCandidates = screenModel::retryCandidates,
                onChangeSetting = {
                    showAddDialog = false
                    screenModel.consumeAddRefusals()
                    showTierDialog = true
                },
                // The dialog stays open while the add is
                // checked: success and tier-hidden refusals
                // close it from the effects above, check and
                // backend refusals stay inline for an in-place
                // retry.
                onAdd = { candidate -> screenModel.addCandidate(candidate) },
                onDismiss = {
                    showAddDialog = false
                    screenModel.consumeAddRefusals()
                },
            )
        }
    }
}

/**
 * A title whose identity drifted mid-lookup and is being
 * re-checked: a cover skeleton with the identifying word,
 * no title and no tap target until the re-check settles.
 */
@Composable
private fun CheckingPlaceholderTile() {
    val identifyingText = stringResource(MR.strings.verse_library_identifying)
    Column(
        modifier = Modifier.semantics { contentDescription = identifyingText },
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(VerseCover.ASPECT_RATIO)
                .clip(RoundedCornerShape(VerseRadius.cover))
                .verseShimmer(),
        )
        Text(
            text = identifyingText,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .padding(top = VerseSpacing.sm)
                .heightIn(min = 40.dp),
        )
    }
}

/**
 * Every title in this list is hidden by the content tier:
 * name the count, lead with Change setting, and keep Add
 * titles as the secondary path.
 */
@Composable
private fun ListTierHiddenState(
    hiddenCount: Int,
    onChangeSetting: () -> Unit,
    onAddTitles: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = VerseSpacing.xl, vertical = VerseSpacing.xxl),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            imageVector = Icons.Outlined.FilterAlt,
            contentDescription = null,
            tint = verseGoldTextColor(),
            modifier = Modifier.size(64.dp),
        )
        Spacer(modifier = Modifier.height(VerseSpacing.sm))
        Text(
            text = if (hiddenCount == 1) {
                stringResource(MR.strings.verse_library_tier_hidden_one)
            } else {
                stringResource(MR.strings.verse_library_tier_hidden_count, hiddenCount)
            },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(modifier = Modifier.height(VerseSpacing.xl))
        VersePrimaryButton(
            text = stringResource(MR.strings.verse_discover_change_content_setting),
            onClick = onChangeSetting,
        )
        Spacer(modifier = Modifier.height(VerseSpacing.sm))
        VerseSecondaryButton(
            text = stringResource(MR.strings.verse_list_add_titles),
            onClick = onAddTitles,
        )
    }
}

@Composable
private fun AddToListDialog(
    candidates: List<VerseListCandidate>,
    candidatesLoading: Boolean,
    candidatesError: Boolean,
    candidatesHiddenCount: Int,
    extensionsReady: Boolean,
    isAdding: Boolean,
    addCheckFailed: Boolean,
    addError: Boolean,
    onRetryCandidates: () -> Unit,
    onChangeSetting: () -> Unit,
    onAdd: (VerseListCandidate) -> Unit,
    onDismiss: () -> Unit,
) {
    // Candidates carry their own hidden count, shown where
    // candidates render — never merged into the list screen's
    // item count.
    // Pre-init the candidate counts are computed against
    // fail-closed warnings and spike before settling: an
    // empty pre-init list is still loading, never "Titles
    // you save…" — that copy is only honest once the
    // managers are ready and the library is truly empty.
    val showCandidatesLoading = candidatesLoading ||
        (!extensionsReady && candidates.isEmpty() && !candidatesError)
    val addCheckFailedText = stringResource(MR.strings.verse_list_add_check_failed)
    val addFailedText = stringResource(MR.strings.verse_list_add_failed)
    // The refusal names itself inside the open dialog, so
    // the retry is the same row, not a reopened dialog.
    // The banner carries no bottom padding of its own:
    // spacing to the next item comes from the LazyColumn
    // arrangement (or the candidates branch's wrapper),
    // and padding here doubled with spacedBy.
    val refusalBanner: @Composable () -> Unit = {
        if (addCheckFailed) {
            Text(
                text = addCheckFailedText,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
            )
        } else if (addError) {
            Text(
                text = addFailedText,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
            )
        }
    }
    val candidatesNotice: @Composable () -> Unit = {
        eu.kanade.tachiyomi.ui.library.unified.VerseTierHiddenNotice(
            hiddenCount = candidatesHiddenCount,
            onChangeSetting = onChangeSetting,
            extensionsReady = extensionsReady,
        )
    }
    // Banner and notice items exist only when they render:
    // an always-emitted item still collects spacedBy
    // spacing around its zero height, leaving phantom
    // blank above the content and shifting it against
    // the candidates branch. showNotice mirrors
    // VerseTierHiddenNotice's own early return exactly
    // (nothing at zero hidden or before the extension
    // managers settle), reading the same state it reads.
    // Stable item keys keep following items anchored
    // when presence flips, so a refusal landing while
    // the candidate list is scrolled does not reset it.
    val hasRefusal = addCheckFailed || addError
    val showNotice = candidatesHiddenCount > 0 && extensionsReady
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(MR.strings.verse_list_add_titles)) },
        // The M3 text slot does not scroll: it hands its
        // content a finite maxHeight (the dialog bound
        // minus title and buttons), and a plain Column
        // taller than that bound simply clips — at large
        // font scales the notice's Change button and the
        // error Retry fell below the fold with no way to
        // reach them. Every branch is therefore a
        // LazyColumn like the candidates list: it wraps
        // its content when it fits (the dialog stays
        // compact, no phantom scroll) and scrolls within
        // the slot when it does not. The dialog's own
        // Cancel sits outside the weighted text slot, so
        // it stays reachable either way.
        text = {
            if (showCandidatesLoading) {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(VerseSpacing.sm),
                ) {
                    if (hasRefusal) {
                        item(key = "refusal-banner") { refusalBanner() }
                    }
                    if (showNotice) {
                        item(key = "tier-notice") { candidatesNotice() }
                    }
                    item(key = "candidates-loading") {
                        Text(
                            text = stringResource(
                                MR.strings.verse_list_candidates_loading,
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    items(
                        count = 3,
                        key = { index -> "candidates-shimmer-$index" },
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(54.dp)
                                .clip(RoundedCornerShape(VerseRadius.cover))
                                .verseShimmer(),
                        )
                    }
                }
            } else if (candidatesError) {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(VerseSpacing.sm),
                ) {
                    if (hasRefusal) {
                        item(key = "refusal-banner") { refusalBanner() }
                    }
                    if (showNotice) {
                        item(key = "tier-notice") { candidatesNotice() }
                    }
                    item(key = "candidates-error") {
                        // Side by side only where both stay
                        // whole (the Profile rows rule):
                        // the unweighted Retry is measured
                        // first and a narrow slot at a
                        // raised font scale left the text
                        // a char-broken sliver, with Retry
                        // vertically centered out of reach.
                        // 448dp is the widest locale pair's
                        // price, ported with real Noto and
                        // Roboto metrics over all 67
                        // locales: Tamil's Retry label
                        // measures 215dp at 15sp Bold by
                        // advance sum (200dp shaped), so
                        // label + button padding (48dp) +
                        // row gap (8dp) + the 140dp
                        // readability floor needs 411dp of
                        // slot, and 448dp is that sum on
                        // the 8dp grid with slack for
                        // shaping variance across devices.
                        // The old 400dp line left Tamil
                        // text 129dp — words whole, but
                        // below the floor. Below 448dp, or
                        // at any raised font scale, the
                        // text stacks full-width above a
                        // full-width Retry.
                        BoxWithConstraints {
                            val stacked = maxWidth < 448.dp ||
                                LocalDensity.current.fontScale > 1f
                            if (stacked) {
                                Column(
                                    verticalArrangement = Arrangement.spacedBy(VerseSpacing.sm),
                                ) {
                                    Text(
                                        text = stringResource(
                                            MR.strings.verse_list_candidates_failed,
                                        ),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme
                                            .onSurfaceVariant,
                                    )
                                    VerseSecondaryButton(
                                        text = stringResource(
                                            MR.strings.verse_profile_retry,
                                        ),
                                        onClick = onRetryCandidates,
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                }
                            } else {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(VerseSpacing.sm),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Text(
                                        text = stringResource(
                                            MR.strings.verse_list_candidates_failed,
                                        ),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme
                                            .onSurfaceVariant,
                                        modifier = Modifier.weight(1f),
                                    )
                                    VerseSecondaryButton(
                                        text = stringResource(
                                            MR.strings.verse_profile_retry,
                                        ),
                                        onClick = onRetryCandidates,
                                    )
                                }
                            }
                        }
                    }
                }
            } else if (candidates.isEmpty()) {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(VerseSpacing.sm),
                ) {
                    if (hasRefusal) {
                        item(key = "refusal-banner") { refusalBanner() }
                    }
                    if (showNotice) {
                        item(key = "tier-notice") { candidatesNotice() }
                    }
                    item(key = "candidates-empty") {
                        Text(
                            text = stringResource(MR.strings.verse_list_no_candidates),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            } else {
                LazyColumn {
                    // No arrangement here: candidate rows
                    // carry their own vertical padding, so
                    // the header items carry the same 8dp
                    // below them the spaced branches get
                    // from spacedBy — header offsets then
                    // match across branches and loading
                    // hands over to candidates without a
                    // jump. Items exist only when present,
                    // as in every branch.
                    if (hasRefusal) {
                        item(key = "refusal-banner") {
                            Box(
                                modifier = Modifier.padding(bottom = VerseSpacing.sm),
                            ) {
                                refusalBanner()
                            }
                        }
                    }
                    if (showNotice) {
                        item(key = "tier-notice") {
                            Box(
                                modifier = Modifier.padding(bottom = VerseSpacing.sm),
                            ) {
                                candidatesNotice()
                            }
                        }
                    }
                    items(
                        count = candidates.size,
                        key = { index ->
                            val candidate = candidates[index]
                            "candidate:${candidate.isAnime}:" +
                                (
                                    candidate.entryId?.toString()
                                        ?: candidate.entryUrl
                                        ?: candidate.title
                                    )
                        },
                    ) { index ->
                        val candidate = candidates[index]
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 56.dp)
                                .semantics { contentDescription = candidate.title }
                                .clickable(
                                    enabled = !isAdding && !candidate.alreadyInList,
                                    onClick = { onAdd(candidate) },
                                )
                                .padding(vertical = VerseSpacing.sm),
                        ) {
                            if (candidate.coverUrl != null) {
                                AsyncImage(
                                    model = candidate.coverUrl,
                                    contentDescription = null,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .size(width = 36.dp, height = 54.dp)
                                        .clip(RoundedCornerShape(VerseRadius.cover)),
                                )
                            } else {
                                Box(
                                    modifier = Modifier
                                        .size(width = 36.dp, height = 54.dp)
                                        .clip(RoundedCornerShape(VerseRadius.cover))
                                        .background(
                                            MaterialTheme.colorScheme.surfaceContainerHigh,
                                        ),
                                )
                            }
                            Spacer(modifier = Modifier.size(VerseSpacing.md))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = candidate.title,
                                    style = MaterialTheme.typography.bodyLarge,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = workTypeLabel(candidate.type),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                )
                            }
                            if (candidate.alreadyInList) {
                                Icon(
                                    imageVector = Icons.Outlined.Check,
                                    contentDescription = stringResource(
                                        MR.strings.verse_list_already_added,
                                    ),
                                    tint = verseGoldTextColor(),
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            // Cancel stays neutral: picking a title is the
            // action here, never a second gold.
            TextButton(
                onClick = onDismiss,
                colors = ButtonDefaults.textButtonColors(
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                ),
            ) {
                Text(stringResource(MR.strings.verse_cancel))
            }
        },
    )
}

// Retry spacing grows 15s/30s/45s (90s cumulative), spanning
// the metadata service's 60s rate-limit cooldown.
private const val MAX_UNRESOLVED_RETRIES = 3
private const val UNRESOLVED_RETRY_DELAY_MS = 15_000L

// One final retry five quiet minutes after the chain
// exhausts; FINAL_UNRESOLVED_ATTEMPT marks that pass so
// it schedules nothing further.
private const val FINAL_UNRESOLVED_RETRY_DELAY_MS = 5 * 60 * 1000L
private const val FINAL_UNRESOLVED_ATTEMPT = MAX_UNRESOLVED_RETRIES + 1

// Library-driven reloads debounce against write bursts.
private const val LIBRARY_RELOAD_DEBOUNCE_MS = 800L

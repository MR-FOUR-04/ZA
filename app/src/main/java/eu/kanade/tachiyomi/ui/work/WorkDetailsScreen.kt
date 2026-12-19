package eu.kanade.tachiyomi.ui.work

import android.content.Intent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.isFinite
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.components.AppBarTitle
import eu.kanade.presentation.theme.VerseSpacing
import eu.kanade.presentation.theme.components.VersePrimaryButton
import eu.kanade.presentation.theme.components.VerseSecondaryButton
import eu.kanade.presentation.util.Screen
import eu.kanade.presentation.work.ManualMatchDialog
import eu.kanade.presentation.work.VerseSocialSection
import eu.kanade.presentation.work.WorkCharactersSection
import eu.kanade.presentation.work.WorkEmptyState
import eu.kanade.presentation.work.WorkErrorState
import eu.kanade.presentation.work.WorkFact
import eu.kanade.presentation.work.WorkFactsCard
import eu.kanade.presentation.work.WorkFranchiseSection
import eu.kanade.presentation.work.WorkGenreChips
import eu.kanade.presentation.work.WorkHeroHeader
import eu.kanade.presentation.work.WorkManualMatchPrompt
import eu.kanade.presentation.work.WorkRelatedSection
import eu.kanade.presentation.work.WorkSectionSkeleton
import eu.kanade.presentation.work.WorkSynopsis
import eu.kanade.presentation.work.isArabicScriptText
import eu.kanade.presentation.work.rememberArabicUiLocale
import eu.kanade.presentation.work.rememberShowAdultContent
import eu.kanade.presentation.work.workFormatLabel
import eu.kanade.presentation.work.workHeroRating
import eu.kanade.presentation.work.workProviderStatusLabel
import eu.kanade.presentation.work.workTypeLabel
import eu.kanade.tachiyomi.data.backend.VerseAuthManager
import eu.kanade.tachiyomi.data.backend.VerseRateResult
import eu.kanade.tachiyomi.data.backend.VerseSocialRepository
import eu.kanade.tachiyomi.data.backend.VerseWorkRatingState
import eu.kanade.tachiyomi.data.metadata.WorkMetadataService
import eu.kanade.tachiyomi.data.metadata.WorkMetadataService.MetadataResult
import eu.kanade.tachiyomi.ui.browse.unified.UnifiedSearchScreen
import eu.kanade.tachiyomi.ui.profile.VerseProfileScreen
import eu.kanade.tachiyomi.ui.sources.ContentTierDialog
import eu.kanade.tachiyomi.util.system.openInBrowser
import eu.kanade.tachiyomi.util.system.toast
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import tachiyomi.domain.backend.model.VerseListResponse
import tachiyomi.domain.work.model.RelatedWork
import tachiyomi.domain.work.model.WorkMatchCandidate
import tachiyomi.domain.work.model.WorkMetadata
import tachiyomi.domain.work.model.WorkType
import tachiyomi.i18n.MR
import tachiyomi.i18n.action_share
import tachiyomi.i18n.status
import tachiyomi.i18n.title
import tachiyomi.i18n.verse_added_to_list
import tachiyomi.i18n.verse_discover_change_content_setting
import tachiyomi.i18n.verse_work_also_known_as
import tachiyomi.i18n.verse_work_find_hint
import tachiyomi.i18n.verse_work_format
import tachiyomi.i18n.verse_work_hidden_title
import tachiyomi.i18n.verse_work_list_failed
import tachiyomi.i18n.verse_work_open_anilist
import tachiyomi.i18n.verse_work_rating_failed
import tachiyomi.i18n.verse_work_tier_checking
import tachiyomi.i18n.verse_work_tier_hidden
import tachiyomi.i18n.verse_work_tier_unchecked
import tachiyomi.i18n.verse_work_tier_unchecked_no_match
import tachiyomi.i18n.verse_work_type
import tachiyomi.i18n.verse_work_year
import tachiyomi.i18n.work_find_in_sources
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.i18n.stringResource
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Details for a work known from metadata (trending, recommendations,
 * related works). The page is always full: hero, genres, synopsis when
 * known, facts, franchise order, characters, related works, and ratings.
 * The primary action searches the user's own sources for this title —
 * adding to the library happens there, on the source entry itself.
 */
data class WorkDetailsScreen(
    val anilistId: Long?,
    val title: String,
    val type: WorkType,
    val coverUrl: String? = null,
    val year: Int? = null,
    val averageScore: Int? = null,
    val titleVariants: List<String> = emptyList(),
    val bannerUrl: String? = null,
    val description: String? = null,
    val genres: List<String> = emptyList(),
    /**
     * The adult flag the caller already knows (TrendingWork and
     * RelatedWork carry it, fail-closed). It gates the navigation
     * enrichment — cover, genres, year, rating — from the first
     * frame, before metadata loads, and keeps gating it when the
     * load fails or finds no match. Exact metadata then decides:
     * a work it proves non-adult shows in full even when this flag
     * was pessimistic. Callers without a trustworthy flag keep
     * the fail-closed default.
     */
    val navIsAdult: Boolean = true,
) : Screen() {

    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        val context = LocalContext.current
        val scope = rememberCoroutineScope()
        val isAnime = type == WorkType.ANIME
        val listState = rememberSaveable(saver = LazyListState.Saver) { LazyListState() }

        var metadata by remember { mutableStateOf<WorkMetadata?>(null) }
        var loading by remember { mutableStateOf(true) }
        var loadFailed by remember { mutableStateOf(false) }
        var noMatch by remember { mutableStateOf(false) }
        var reloadKey by remember { mutableIntStateOf(0) }
        var ratingsReloadKey by remember { mutableIntStateOf(0) }
        // Incremented whenever a metadata or ratings load lands,
        // including landings that republish equal values: the
        // social section settles its Retry feedback on it, so a
        // retry that fails the same way twice still re-enables
        // the button instead of wedging it on unchanged keys.
        var socialLoadGeneration by remember { mutableIntStateOf(0) }

        // Saveable: rotation keeps the picker open with the typed
        // query instead of dropping the user back to the page.
        var showManualMatch by rememberSaveable { mutableStateOf(false) }
        var showTierDialog by rememberSaveable { mutableStateOf(false) }
        var manualCandidates by remember { mutableStateOf<List<WorkMatchCandidate>?>(null) }
        var manualLoadFailed by remember { mutableStateOf(false) }
        var manualReloadKey by remember { mutableIntStateOf(0) }
        var manualQuery by rememberSaveable { mutableStateOf(title) }

        var ratingState by remember { mutableStateOf<VerseWorkRatingState?>(null) }
        // The identity ratingState is keyed to. The section
        // renders ratingState only while this equals the
        // current confident identity, so the frame an
        // identity flip lands already shows the checking
        // skeleton instead of the previous work's aggregate
        // and chips while the refetch runs.
        var ratingStateIdentity by remember { mutableStateOf<Long?>(null) }
        // Per-tap rating sequence: each rating tap takes the
        // next value, and only the latest tap's completion or
        // rollback may write ratingState. A stale completion
        // landing after a newer tap can never overwrite the
        // rating state that superseded it; a reload landing
        // mid-write merges the tap's selection instead of
        // staling it. The repository sequence claimed
        // alongside it orders the server writes the same way.
        var ratingTapGeneration by remember { mutableIntStateOf(0) }
        // Last server-confirmed rating state for
        // ratingBaselineIdentity: a superseded write that
        // still landed advances it, so the latest tap's
        // failure rolls back to what the server holds.
        // ratingBaselineTap is the tap sequence whose
        // outcome the baseline reflects: a completion only
        // advances it when its tap is at least that new, so
        // an older tap's late landing (its refetch runs
        // outside the repository mutex) never regresses it.
        // ratingBaselineSequence is the repository sequence
        // watermark the baseline reflects, and
        // ratingFailedTap the latest tap that settled as
        // Failed: a landed older tap can still be
        // refetching when a newer tap fails, so the Failed
        // handler first applies the landed snapshot the
        // repository recorded at PUT time, and a landed
        // completion arriving after that failure repaints
        // the baseline it just advanced instead of leaving
        // the rollback's stale paint up.
        // ratingBaselineAccountId keys the baseline to the
        // account it was confirmed for, so an account swap
        // without a reload never rolls the new account's
        // failed tap back to the previous account's score.
        // A fetch seeds the baseline only across a clean
        // window (no tap claimed, settled, or in flight,
        // same account throughout — see the repository
        // fetch guard): the fetched score reads the local
        // store, which holds an in-flight tap's
        // write-ahead.
        var ratingBaseline by remember { mutableStateOf<VerseWorkRatingState?>(null) }
        var ratingBaselineIdentity by remember { mutableStateOf<Long?>(null) }
        var ratingBaselineAccountId by remember { mutableStateOf<String?>(null) }
        var ratingBaselineTap by remember { mutableIntStateOf(0) }
        var ratingBaselineSequence by remember { mutableStateOf(0L) }
        var ratingFailedTap by remember { mutableIntStateOf(0) }
        // Latest tap whose write never started (job
        // cancelled before rate() was entered): the
        // baseline is truth for it like a failure, minus
        // the toast, so an older tap's landing repaints
        // past it and the terminal settlement repaints
        // confirmed truth.
        var ratingCancelledTap by remember { mutableIntStateOf(0) }
        // A failed tap whose toast the skeleton wedge
        // window suppressed (a double identity flip
        // rekeyed this work to skeleton while another
        // work's tap superseded the tap generation, so
        // the handler's paint gate stayed shut): the
        // next truth paint for that same identity
        // replays it once. Keyed to the tap's identity,
        // the generation recorded with it (any claim
        // since would have cleared it), and the write's
        // account (an account change clears it, so the
        // previous account's failure never surfaces
        // under the new one). An identity flip alone
        // never clears it.
        var ratingPendingFailureToastTap by remember { mutableIntStateOf(0) }
        var ratingPendingFailureToastIdentity by remember { mutableStateOf<Long?>(null) }
        var ratingPendingFailureToastGeneration by remember { mutableIntStateOf(0) }
        var ratingPendingFailureToastAccountId by remember { mutableStateOf<String?>(null) }
        var lastAccountId by remember {
            mutableStateOf(Injekt.get<VerseAuthManager>().currentUser?.id)
        }
        var verseLists by remember { mutableStateOf<List<VerseListResponse>>(emptyList()) }
        var verseSignedIn by remember { mutableStateOf(false) }

        val ratingFailedText = stringResource(MR.strings.verse_work_rating_failed)
        val addedToListText = stringResource(MR.strings.verse_added_to_list)
        val listFailedText = stringResource(MR.strings.verse_work_list_failed)

        LaunchedEffect(anilistId, title, reloadKey) {
            loading = true
            loadFailed = false
            noMatch = false
            val service = Injekt.get<WorkMetadataService>()
            when (
                val result = service.getMetadataResult(
                    title = title,
                    isAnime = isAnime,
                    anilistId = anilistId,
                )
            ) {
                is MetadataResult.Success -> metadata = result.metadata

                is MetadataResult.NoMatch -> {
                    metadata = null
                    noMatch = true
                }

                is MetadataResult.Failure -> {
                    metadata = null
                    loadFailed = true
                }
            }
            loading = false
            socialLoadGeneration++
        }

        // Manual-match candidates load only while the picker is open;
        // they are suggestions and are never cached as fact.
        LaunchedEffect(showManualMatch, manualReloadKey, manualQuery) {
            if (!showManualMatch) return@LaunchedEffect
            // Capture the query this run serves: a dismissal or a
            // newer query cancels the effect, and a cancelled search
            // must never write its (null) result over the new state.
            val query = manualQuery
            manualCandidates = null
            manualLoadFailed = false
            val candidates = try {
                Injekt.get<WorkMetadataService>().searchMatchCandidates(
                    title = query,
                    alternateTitles = if (query == title) titleVariants else emptyList(),
                    isAnime = isAnime,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            if (manualQuery != query) return@LaunchedEffect
            manualCandidates = candidates
            manualLoadFailed = candidates == null
        }

        // Identity is exact only when this load proved it: metadata
        // at confidence 3, full stop. A navigation id that merely
        // equals a guarded (confidence 2) result's id proves nothing
        // — the service already rejected that id by title (e.g.
        // AniList renamed the work), so ratings, share links, the
        // AniList button, and enrichment key on confidence 3 only,
        // with no same-id exception.
        val currentMetadata = metadata
        val confidentAnilistId = currentMetadata
            ?.takeIf { it.matchConfidence == 3 }
            ?.anilistId
        // Live identity for in-flight social writes: callbacks
        // capture the identity at tap time and compare against
        // this at landing time, so a completion or toast for a
        // superseded identity is dropped instead of landing on
        // (or blaming) the work now resolved.
        val currentConfidentAnilistId by rememberUpdatedState(confidentAnilistId)

        // Fires a failure toast the skeleton wedge
        // window suppressed, once, when a truth paint
        // for the tap's own identity lands. The claim
        // requires the generation recorded with the
        // marker (any claim since would have cleared
        // it), the write's account still signed in, and
        // this identity still current; check, clear,
        // and toast run in one main-thread segment, so
        // the toast fires exactly once.
        fun replayPendingFailureToast(identity: Long) {
            if (ratingPendingFailureToastTap != 0 &&
                ratingPendingFailureToastIdentity == identity &&
                ratingPendingFailureToastAccountId ==
                Injekt.get<VerseAuthManager>().currentUser?.id &&
                ratingTapGeneration == ratingPendingFailureToastGeneration &&
                currentConfidentAnilistId == identity
            ) {
                ratingPendingFailureToastTap = 0
                ratingPendingFailureToastIdentity = null
                ratingPendingFailureToastGeneration = 0
                ratingPendingFailureToastAccountId = null
                context.toast(ratingFailedText)
            }
        }

        // One bounded re-read after a skeleton rekey:
        // the tap handler's paint never landed — it ran
        // under a stale identity token, or its paint
        // gate stayed shut because another identity's
        // tap superseded the generation (the skeleton
        // wedge). Armed by the ratings load when the
        // flight is already drained, and by a
        // Success/Failed handler whose paint was
        // blocked while the skeleton is up and its
        // settlement drained the flight. Paints and
        // seeds settled local truth under the same
        // clean-window discipline, then replays a
        // pending failure toast. Bounded by settlement
        // generation: each pass consumes one generation
        // and re-arms only when the generation moved
        // with the flight drained again. Claims are
        // blocked under the skeleton (no rating
        // controls render), so the flight only shrinks:
        // the generations it can consume are the
        // settlements of taps claimed before the rekey,
        // a finite set, and the loop terminates. A
        // flight still active owns the paint through
        // its handler; an account change restarts the
        // ratings load instead. A failed re-read fetch
        // paints the load-failed state with its Retry
        // instead of skeletoning forever.
        fun launchRatingReread(identity: Long) {
            val repository = Injekt.get<VerseSocialRepository>()
            scope.launch {
                var rereadGeneration: Long? = null
                while (true) {
                    if (currentConfidentAnilistId != identity) return@launch
                    val guard = repository.ratingFetchGuard(
                        title,
                        isAnime,
                        identity,
                    )
                    if (guard.inFlightTaps > 0) return@launch
                    if (rereadGeneration == guard.settlementGeneration) return@launch
                    rereadGeneration = guard.settlementGeneration
                    val sequenceAtReread = repository.currentRatingSequence(
                        title,
                        isAnime,
                        identity,
                    )
                    val generationAtReread = ratingTapGeneration
                    val accountAtReread =
                        Injekt.get<VerseAuthManager>().currentUser?.id
                    val fresh = repository.ratingState(title, isAnime, identity)
                    val repoCleanNow = repository.ratingFetchClean(
                        guard,
                        title,
                        isAnime,
                        identity,
                    )
                    val accountSameNow =
                        Injekt.get<VerseAuthManager>().currentUser?.id == accountAtReread
                    val generationSameNow = ratingTapGeneration == generationAtReread
                    if (currentConfidentAnilistId == identity &&
                        repoCleanNow &&
                        accountSameNow &&
                        generationSameNow
                    ) {
                        ratingState = fresh
                        ratingStateIdentity = identity
                        ratingBaseline = fresh
                        ratingBaselineIdentity = identity
                        ratingBaselineAccountId = accountAtReread
                        ratingBaselineTap = generationAtReread
                        ratingBaselineSequence = sequenceAtReread
                        ratingFailedTap = 0
                        socialLoadGeneration++
                        replayPendingFailureToast(identity)
                        return@launch
                    }
                    val guardNow = repository.ratingFetchGuard(
                        title,
                        isAnime,
                        identity,
                    )
                    if (guardNow.inFlightTaps > 0) return@launch
                    if (Injekt.get<VerseAuthManager>().currentUser?.id != accountAtReread) {
                        return@launch
                    }
                    if (guardNow.settlementGeneration == rereadGeneration) return@launch
                }
            }
        }

        // Arms the bounded re-read from a rating handler
        // whose paint was blocked while this identity's
        // section still skeletons and the settlement
        // drained its flight: without it the skeleton
        // wedges, because the ratings load armed its
        // re-read only for an already-drained flight and
        // the handler's paint gate (the generation,
        // which another identity's tap superseded) never
        // opens.
        fun launchRereadIfSkeletonWedged(identity: Long) {
            if (currentConfidentAnilistId != identity ||
                ratingStateIdentity != identity ||
                ratingState != null
            ) {
                return
            }
            val guard = Injekt.get<VerseSocialRepository>()
                .ratingFetchGuard(title, isAnime, identity)
            if (guard.inFlightTaps == 0) {
                launchRatingReread(identity)
            }
        }

        // Enrichment (type, genres, description, banner, related,
        // characters) displays only for exact identity. At confidence
        // 2 the page shows the opened work's own navigation data and
        // an honest no-extra-info state for the rest.
        val enrichmentTrusted = currentMetadata != null &&
            currentMetadata.matchConfidence == 3
        val trustedMetadata = metadata?.takeIf { enrichmentTrusted }

        // What the ratings card and hero may show: the rating
        // state only while it is keyed to the identity now
        // resolved. An identity flip therefore clears the
        // chips in the same frame it lands (the section
        // skeletons, or shows unavailable for a null id)
        // instead of rendering the previous work's numbers
        // until the refetch below returns.
        val displayRatingState = ratingState.takeIf {
            ratingStateIdentity == confidentAnilistId
        }

        // Ratings are per-account: an account change
        // re-runs this load so a swap never leaves the
        // previous account's score on screen. The fetch
        // guard below keeps any in-flight tap's outcome
        // authoritative across the reload.
        val authState by Injekt.get<VerseAuthManager>().state.collectAsState()
        LaunchedEffect(confidentAnilistId, title, ratingsReloadKey, authState) {
            val repository = Injekt.get<VerseSocialRepository>()
            // A pending failure toast is the previous
            // account's feedback: clear it before the
            // reload so it can never fire under the new
            // account. The clear keys on the marker's
            // own account: this segment can run after a
            // handler already recorded a marker for the
            // new account, and that marker is the new
            // account's feedback, not the previous
            // one's.
            val accountIdNow = Injekt.get<VerseAuthManager>().currentUser?.id
            if (accountIdNow != lastAccountId) {
                lastAccountId = accountIdNow
                if (ratingPendingFailureToastAccountId != accountIdNow) {
                    ratingPendingFailureToastTap = 0
                    ratingPendingFailureToastIdentity = null
                    ratingPendingFailureToastGeneration = 0
                    ratingPendingFailureToastAccountId = null
                }
            }
            // Sign-in state first: the ratings card must never flash a
            // sign-in prompt at a signed-in user.
            verseSignedIn = Injekt.get<VerseAuthManager>().isSignedIn
            // The tap generation, the repository fetch
            // guard, and the account are captured before
            // the fetch: the fetched score reads the local
            // store, which holds an in-flight tap's
            // write-ahead, so a tap claimed before this
            // fetch that settles during it (or is still in
            // flight at persist) makes the snapshot unfit
            // to paint over the tap's own outcome or to
            // seed the confirmed baseline. Only a clean
            // window — generation, settlement generation,
            // and account unchanged, no tap in flight —
            // may do either. An identity change still
            // paints (the new work needs its state on
            // screen) and seeds on its own work's guard.
            val tapGenerationAtFetch = ratingTapGeneration
            val guardAtFetch = confidentAnilistId?.let {
                repository.ratingFetchGuard(title, isAnime, it)
            }
            val sequenceAtFetch = confidentAnilistId?.let {
                repository.currentRatingSequence(title, isAnime, it)
            } ?: 0L
            val accountAtFetch = Injekt.get<VerseAuthManager>().currentUser?.id
            val fetched = confidentAnilistId?.let {
                repository.ratingState(title, isAnime, it)
            }
            // Eval, paint, and seed run in one main-thread
            // segment with no suspension between them, so
            // no tap can settle inside the window the way
            // it can in the screen models' split persist.
            // The identity-change paint still needs the
            // skeleton rule: a tap settling during the
            // other work's window had its handler blocked
            // by the identity token, so painting this
            // fetch's snapshot (a write-ahead or
            // pre-landing read) would overwrite its
            // outcome. Rekey to skeleton instead: a tap
            // still in flight paints post-rekey, and a
            // drained flight gets one bounded re-read.
            val repoClean = confidentAnilistId == null ||
                guardAtFetch == null ||
                repository.ratingFetchClean(guardAtFetch, title, isAnime, confidentAnilistId)
            val accountSame =
                Injekt.get<VerseAuthManager>().currentUser?.id == accountAtFetch
            val generationSame = ratingTapGeneration == tapGenerationAtFetch
            val fetchClean = repoClean && accountSame && generationSame
            val identityChanged = ratingStateIdentity != confidentAnilistId
            val skeletonRekey = fetched != null &&
                identityChanged &&
                (!repoClean || !accountSame)
            ratingState = when {
                skeletonRekey -> null
                fetched != null && !fetchClean && !identityChanged -> ratingState
                else -> fetched
            }
            ratingStateIdentity = confidentAnilistId
            if (!skeletonRekey &&
                repoClean &&
                accountSame &&
                (generationSame || identityChanged)
            ) {
                ratingBaseline = fetched
                ratingBaselineIdentity = confidentAnilistId
                ratingBaselineAccountId = accountAtFetch
                ratingBaselineTap = tapGenerationAtFetch
                ratingBaselineSequence = sequenceAtFetch
                ratingFailedTap = 0
            }
            // A persist that paints fetched truth is a
            // truth paint like the screen models'
            // persist: replay a failure toast the
            // wedge window suppressed (its handler ran
            // while this identity's paint was still
            // blocked, so the marker waited for a
            // truth paint). The replay self-gates on
            // the marker's identity, generation, and
            // account, so it fires exactly once and
            // only for this work under its write's
            // account; without this call the marker
            // strands and the toast is lost.
            if (confidentAnilistId != null &&
                !skeletonRekey &&
                (fetchClean || identityChanged)
            ) {
                replayPendingFailureToast(confidentAnilistId)
            }
            if (ratingState == null &&
                confidentAnilistId != null &&
                repository.ratingFetchGuard(title, isAnime, confidentAnilistId)
                    .inFlightTaps == 0
            ) {
                // The section skeletons on a null rating
                // state (the rekey above, or a
                // same-identity persist keeping a rekey's
                // null across an account-swap reload): a
                // drained flight gets the bounded re-read
                // now; a flight still active arms it from
                // its handler when the settlement drains
                // it with the paint still blocked (the
                // skeleton wedge).
                launchRatingReread(confidentAnilistId)
            }
            verseLists = repository.myLists()
            socialLoadGeneration++
        }

        // The identity this screen was opened with (source title/cover,
        // or AniList's own for trending) is primary. Metadata replaces
        // or fills it only on exact identity, and the opened cover
        // stays — it is the cover the user tapped — except for an
        // adult work below the ALL tier, gated just below.
        val arabicUi = rememberArabicUiLocale()
        // Provider enrichment for an adult work never surfaces below
        // the ALL tier — cover, banner, synopsis, genres, and the
        // provider facts all follow the live tier flow, so lowering
        // the tier with this page in the back stack replaces the
        // enrichment with the tier-hidden state instead of leaving
        // the opened-at-ALL page on screen. Metadata lives in plain
        // remember, so returning from the back stack (or rotating)
        // reloads it: the navigation flag gates that whole window —
        // and a Failure/NoMatch window indefinitely — from frame
        // one, cover cache included. Once exact metadata lands it
        // decides instead, so a pessimistic navigation flag on a
        // non-adult work only gates until the load completes.
        val showAdult = rememberShowAdultContent()
        val adultHidden = !showAdult && (trustedMetadata?.isAdult ?: navIsAdult)
        // Two kinds of hidden: proven (exact metadata says adult)
        // and navigation-flag-only (adult status unproven — the
        // load failed, found no match, or matched only guardedly).
        // Recovery actions stay available in the flag-only case:
        // Retry only reloads and the gate recomputes from landed
        // metadata, and the manual picker already filters its
        // candidates by tier, so neither can leak adult enrichment.
        // Proven-adult keeps the full suppression below.
        val provenAdultHidden = !showAdult && trustedMetadata?.isAdult == true
        val flagOnlyHidden = adultHidden && !provenAdultHidden
        // The manual prompt is the recovery when the check finished
        // without an exact match (no match at all, or a guarded
        // one whose enrichment stays hidden).
        val manualRecovery = !loading && (noMatch || (metadata != null && !enrichmentTrusted))
        // Flag-only hidden with a finished check leads with its
        // recovery — Retry after a failed load, the manual prompt
        // after no match — and the tier card follows below. A
        // failed load may just be offline; leading with the
        // biometric-gated content setting would misdiagnose it.
        val flagOnlyRecovery = flagOnlyHidden && (loadFailed || manualRecovery)
        // Exact identity without an AniList id came from Jikan
        // while AniList could not answer: ratings stay unavailable
        // but retryable, and Retry re-runs the load, which retries
        // AniList once its cooldown has passed.
        val jikanOnlyIdentity = trustedMetadata != null && trustedMetadata.anilistId == null
        // The real title is itself adult metadata below ALL: the
        // hero and the app bar show a neutral title while hidden,
        // exactly like the Library hides the work entirely. The
        // real title still drives the load and the manual search.
        val displayTitle = if (adultHidden) {
            stringResource(MR.strings.verse_work_hidden_title)
        } else {
            trustedMetadata?.title?.takeIf { it.isNotBlank() } ?: title
        }
        val displayType = trustedMetadata?.type ?: type
        val displayCover = if (adultHidden) null else coverUrl ?: trustedMetadata?.coverUrl
        val displayYear = (year ?: trustedMetadata?.year).takeIf { !adultHidden }
        val heroRating = if (adultHidden) {
            null
        } else {
            workHeroRating(
                // A stale aggregate predates the just-saved
                // rating: drop it so the hero never presents
                // its average as current (the AniList/metadata
                // fallbacks inside stay honest).
                displayRatingState?.let {
                    if (it.aggregateStale) it.copy(aggregate = null) else it
                },
                trustedMetadata?.averageScore ?: averageScore,
                // A Jikan-only identity's score is MyAnimeList's,
                // not AniList's: label it by its real source. The
                // navigation fallback score keeps the AniList
                // label, so the flag requires the trusted
                // metadata itself to carry the score.
                metadataScoreIsMal = trustedMetadata?.let {
                    it.averageScore != null && it.anilistId == null && it.malId != null
                } == true,
            )
        }
        val displayDescription = when {
            adultHidden -> null
            arabicUi && !description.isNullOrBlank() && isArabicScriptText(description) -> description
            else -> trustedMetadata?.description?.takeIf { it.isNotBlank() } ?: description
        }
        val displayGenres = when {
            adultHidden -> emptyList()
            arabicUi && genres.any { isArabicScriptText(it) } -> genres
            else -> trustedMetadata?.genres?.takeIf { it.isNotEmpty() } ?: genres
        }
        val displayBanner = if (adultHidden) {
            null
        } else {
            bannerUrl ?: trustedMetadata?.bannerUrl
                ?.takeIf { !trustedMetadata.isAdult || showAdult }
        }
        val displayStatus = workProviderStatusLabel(trustedMetadata?.status)
            .takeIf { !adultHidden }
        // Auto-open variants come from exact metadata or from the
        // opened work's own navigation variants, never from a guarded
        // match.
        val displayVariants = trustedMetadata?.titleVariants ?: titleVariants

        val openInSources: (String, List<String>) -> Unit = { searchTitle, variants ->
            navigator.push(
                UnifiedSearchScreen(
                    initialQuery = searchTitle,
                    highlightTitles = variants.ifEmpty { listOf(searchTitle) },
                    autoOpenSingleExact = true,
                ),
            )
        }
        val openWorkPage: (RelatedWork) -> Unit = { related ->
            // A related work without a real AniList id (e.g. from
            // Jikan) has no work page to open; search for it instead.
            val relatedId = related.anilistId
            if (relatedId != null && relatedId > 0) {
                navigator.push(
                    WorkDetailsScreen(
                        anilistId = relatedId,
                        title = related.title,
                        type = related.type,
                        coverUrl = related.coverUrl,
                        year = related.year,
                        titleVariants = related.titleVariants,
                        navIsAdult = related.isAdult,
                    ),
                )
            } else {
                openInSources(related.title, related.titleVariants)
            }
        }
        val openInBrowser: () -> Unit = {
            val kind = if (isAnime) "anime" else "manga"
            val url = "https://anilist.co/$kind/$confidentAnilistId"
            // Guarded wrapper: a raw ACTION_VIEW crashes with
            // ActivityNotFoundException when no browser resolves it.
            context.openInBrowser(url)
        }
        val shareWork: () -> Unit = {
            // The link rides along only for exact identity; otherwise
            // the share is the opened work's title alone.
            val text = if (confidentAnilistId != null) {
                val kind = if (isAnime) "anime" else "manga"
                "$displayTitle\nhttps://anilist.co/$kind/$confidentAnilistId"
            } else {
                displayTitle
            }
            val intent = Intent(Intent.ACTION_SEND).apply {
                this.type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, text)
            }
            try {
                context.startActivity(Intent.createChooser(intent, displayTitle))
            } catch (e: Exception) {
                context.toast(e.message)
            }
        }

        Scaffold(
            topBar = {
                // The hero already shows the title; the bar title fades in
                // only after the hero scrolls away.
                val isFirstItemVisible by remember {
                    derivedStateOf { listState.firstVisibleItemIndex == 0 }
                }
                val isFirstItemScrolled by remember {
                    derivedStateOf { listState.firstVisibleItemScrollOffset > 0 }
                }
                val titleAlpha by animateFloatAsState(
                    if (!isFirstItemVisible) 1f else 0f,
                    label = "Top Bar Title",
                )
                val backgroundAlpha by animateFloatAsState(
                    if (!isFirstItemVisible || isFirstItemScrolled) 1f else 0f,
                    label = "Top Bar Background",
                )
                AppBar(
                    titleContent = {
                        // While the bar title is transparent the hero
                        // title below is the one TalkBack stop for
                        // it: clear the bar title's semantics so it
                        // never lands as a duplicate invisible stop.
                        AppBarTitle(
                            displayTitle,
                            modifier = Modifier
                                .alpha(titleAlpha)
                                .then(
                                    if (titleAlpha < 0.5f) {
                                        Modifier.clearAndSetSemantics {}
                                    } else {
                                        Modifier
                                    },
                                ),
                        )
                    },
                    backgroundColor = MaterialTheme.colorScheme
                        .surfaceContainer
                        .copy(alpha = backgroundAlpha),
                    navigateUp = navigator::pop,
                )
            },
        ) { paddingValues ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(paddingValues),
                contentAlignment = Alignment.TopCenter,
            ) {
                LazyColumn(
                    state = listState,
                    // Readable measure on tablets instead of edge-to-edge
                    // stretching; phones are unaffected.
                    modifier = Modifier
                        .widthIn(max = 840.dp)
                        .fillMaxSize(),
                    contentPadding = PaddingValues(bottom = VerseSpacing.sectionGap),
                ) {
                    item(key = "hero", contentType = "hero") {
                        if (provenAdultHidden) {
                            // Terminal page: the compact hero and the
                            // tier card are the whole content, so
                            // they center as one block in the
                            // viewport instead of stranding a void
                            // below them, and the sole action takes
                            // the gold primary. A LazyColumn item's
                            // constraints are unbounded, so the
                            // viewport height comes from the list's
                            // own layout info (minus its content
                            // padding), converted from pixels.
                            // heightIn(min = viewport) centers the
                            // block in portrait but lets it grow
                            // past the viewport in landscape or at
                            // large font scales, so the LazyColumn
                            // scrolls and Change stays reachable by
                            // touch — fillParentMaxHeight clipped
                            // the overflow instead.
                            val density = LocalDensity.current
                            val layoutInfo = listState.layoutInfo
                            val viewportHeight = with(density) {
                                (
                                    layoutInfo.viewportSize.height -
                                        layoutInfo.beforeContentPadding -
                                        layoutInfo.afterContentPadding
                                    ).coerceAtLeast(0).toDp()
                            }
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = viewportHeight),
                                verticalArrangement = Arrangement.Center,
                            ) {
                                WorkHeroHeader(
                                    title = displayTitle,
                                    type = displayType,
                                    coverModel = displayCover,
                                    bannerModel = displayBanner,
                                    rating = heroRating?.first,
                                    ratingLabel = heroRating?.second,
                                    year = displayYear,
                                    statusText = displayStatus,
                                    formatText = workFormatLabel(
                                        trustedMetadata?.format,
                                    ).takeIf { !adultHidden },
                                    countText = null,
                                    onCoverClick = null,
                                    compact = true,
                                )
                                WorkEmptyState(
                                    message = stringResource(
                                        MR.strings.verse_work_tier_hidden,
                                    ),
                                    actionLabel = stringResource(
                                        MR.strings.verse_discover_change_content_setting,
                                    ),
                                    onAction = { showTierDialog = true },
                                    // The action opens the content
                                    // setting, not a refresh: its
                                    // icon says so.
                                    actionIcon = Icons.Outlined.Tune,
                                    icon = Icons.Outlined.Shield,
                                    primaryAction = true,
                                    centered = true,
                                )
                            }
                        } else {
                            WorkHeroHeader(
                                title = displayTitle,
                                type = displayType,
                                coverModel = displayCover,
                                bannerModel = displayBanner,
                                rating = heroRating?.first,
                                ratingLabel = heroRating?.second,
                                year = displayYear,
                                statusText = displayStatus,
                                formatText = workFormatLabel(trustedMetadata?.format)
                                    .takeIf { !adultHidden },
                                countText = null,
                                onCoverClick = null,
                                // Hidden works get no empty banner
                                // void: a compact header, then the
                                // state card.
                                compact = adultHidden,
                            )
                        }
                    }

                    // Flag-only hidden with a finished check leads
                    // with its recovery: Retry is the primary action
                    // after a failed load (the cause may be offline,
                    // not the tier), and the manual prompt is the
                    // primary recovery after no match. The tier
                    // card follows below as the secondary path.
                    // Proven-adult never reaches here: its tier card
                    // stays the sole action, unchanged.
                    if (flagOnlyRecovery && loadFailed) {
                        item(key = "error", contentType = "error") {
                            WorkErrorState(
                                onRetry = { reloadKey++ },
                                primaryRetry = true,
                                modifier = Modifier.padding(top = VerseSpacing.sectionGap),
                            )
                        }
                    }
                    if (flagOnlyRecovery && manualRecovery) {
                        item(key = "no_match", contentType = "no_match") {
                            // The screen's primary recovery in this
                            // state, so it takes the gold primary;
                            // the tier card's Change action below
                            // stays secondary — one gold per state.
                            WorkManualMatchPrompt(
                                onFindClick = { showManualMatch = true },
                                modifier = Modifier.padding(top = VerseSpacing.sectionGap),
                                primary = true,
                            )
                        }
                    }

                    // DESIGN.md §5 order: primary action first, then genres,
                    // then the short synopsis. Below ALL an adult work
                    // shows the tier-hidden state here instead: the
                    // setting is named plainly and its own dialog is
                    // the way back, exactly like a tier-hidden
                    // catalogue. Raising the tier restores the page.
                    // Flag-only hidden says honestly that the title
                    // could not be checked yet instead of claiming
                    // the setting is hiding a proven adult title.
                    item(key = "find", contentType = "find") {
                        if (adultHidden) {
                            // Proven-adult renders its centered
                            // terminal block in the hero item above;
                            // this item carries only the flag-only
                            // states.
                            when {
                                provenAdultHidden -> Unit

                                loading -> {
                                    // Flag-only gate, check still
                                    // running: progress stands in for
                                    // the tier card. The biometric
                                    // Change action is withheld until
                                    // the check settles — leading with
                                    // it would misdiagnose a slow
                                    // network as a tier problem, and
                                    // no copy here promises a Retry
                                    // that does not exist yet.
                                    Column(
                                        modifier = Modifier.padding(
                                            top = VerseSpacing.sectionGap,
                                        ),
                                        verticalArrangement = Arrangement.spacedBy(
                                            VerseSpacing.md,
                                        ),
                                    ) {
                                        Text(
                                            text = stringResource(
                                                MR.strings.verse_work_tier_checking,
                                            ),
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme
                                                .onSurfaceVariant,
                                            modifier = Modifier.padding(
                                                horizontal = VerseSpacing.screen,
                                            ),
                                        )
                                        WorkSectionSkeleton()
                                    }
                                }

                                else -> {
                                    // Settled flag-only: the recovery
                                    // above leads (gold Retry after a
                                    // failed load, gold manual prompt
                                    // after no match), and the wording
                                    // matches it — "Try again" only
                                    // where a Retry actually exists.
                                    WorkEmptyState(
                                        message = stringResource(
                                            if (loadFailed) {
                                                MR.strings.verse_work_tier_unchecked
                                            } else {
                                                MR.strings.verse_work_tier_unchecked_no_match
                                            },
                                        ),
                                        actionLabel = stringResource(
                                            MR.strings.verse_discover_change_content_setting,
                                        ),
                                        onAction = { showTierDialog = true },
                                        modifier = Modifier.padding(
                                            top = VerseSpacing.sectionGap,
                                        ),
                                        actionIcon = Icons.Outlined.Tune,
                                        icon = Icons.Outlined.Shield,
                                    )
                                }
                            }
                            return@item
                        }
                        Column(
                            modifier = Modifier.padding(
                                start = VerseSpacing.screen,
                                top = VerseSpacing.screen,
                                end = VerseSpacing.screen,
                            ),
                            verticalArrangement = Arrangement.spacedBy(VerseSpacing.sm),
                        ) {
                            VersePrimaryButton(
                                text = stringResource(MR.strings.work_find_in_sources),
                                onClick = { openInSources(displayTitle, displayVariants) },
                                icon = Icons.Filled.Search,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Text(
                                text = stringResource(MR.strings.verse_work_find_hint),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            // Share/AniList pair, measured like the
                            // work-page toggle row: equal halves
                            // starved the AniList label to 8 lines
                            // inside 64dp (Tamil, 320dp/fontScale
                            // 2.0), so the halves survive only where
                            // both labels fit three lines with no
                            // word broken; elsewhere Share stacks
                            // full-width above AniList full-width.
                            // Order, actions, and 48dp floors are
                            // the same in both shapes; Share alone
                            // already spans the row.
                            val shareLabel = stringResource(MR.strings.action_share)
                            val anilistLabel = if (confidentAnilistId != null) {
                                stringResource(MR.strings.verse_work_open_anilist)
                            } else {
                                null
                            }
                            BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                                val labelStyle = MaterialTheme.typography.labelLarge
                                val density = LocalDensity.current
                                val layoutDirection = LocalLayoutDirection.current
                                val measurer = rememberTextMeasurer()
                                val stacked = remember(
                                    shareLabel,
                                    anilistLabel,
                                    maxWidth,
                                    measurer,
                                    density.density,
                                    density.fontScale,
                                    layoutDirection,
                                    labelStyle,
                                ) {
                                    workDetailsActionsStacked(
                                        measurer = measurer,
                                        density = density,
                                        layoutDirection = layoutDirection,
                                        labelStyle = labelStyle,
                                        shareLabel = shareLabel,
                                        anilistLabel = anilistLabel,
                                        rowWidth = maxWidth,
                                    )
                                }
                                if (stacked && anilistLabel != null) {
                                    Column(
                                        verticalArrangement = Arrangement.spacedBy(
                                            VerseSpacing.sm,
                                        ),
                                    ) {
                                        VerseSecondaryButton(
                                            text = shareLabel,
                                            onClick = shareWork,
                                            icon = Icons.Outlined.Share,
                                            modifier = Modifier.fillMaxWidth(),
                                        )
                                        VerseSecondaryButton(
                                            text = anilistLabel,
                                            onClick = openInBrowser,
                                            icon = Icons.Outlined.Public,
                                            modifier = Modifier.fillMaxWidth(),
                                        )
                                    }
                                } else {
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(
                                            VerseSpacing.sm,
                                        ),
                                    ) {
                                        VerseSecondaryButton(
                                            text = shareLabel,
                                            onClick = shareWork,
                                            icon = Icons.Outlined.Share,
                                            modifier = Modifier.weight(1f),
                                        )
                                        if (anilistLabel != null) {
                                            VerseSecondaryButton(
                                                text = anilistLabel,
                                                onClick = openInBrowser,
                                                icon = Icons.Outlined.Public,
                                                modifier = Modifier.weight(1f),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if (displayGenres.isNotEmpty()) {
                        item(key = "genres", contentType = "genres") {
                            WorkGenreChips(
                                genres = displayGenres,
                                onGenreClick = { genre ->
                                    navigator.push(UnifiedSearchScreen(initialGenre = genre))
                                },
                                modifier = Modifier.padding(top = VerseSpacing.screen),
                            )
                        }
                    }

                    if (!displayDescription.isNullOrBlank()) {
                        item(key = "synopsis", contentType = "synopsis") {
                            WorkSynopsis(
                                description = displayDescription,
                                onRefresh = null,
                            )
                        }
                    }

                    if (loading && !adultHidden) {
                        item(key = "skeleton", contentType = "skeleton") {
                            // Below-fold placeholders only: the hero above is
                            // already real, so no second hero skeleton.
                            WorkSectionSkeleton()
                        }
                    }

                    // Non-hidden failed load: the error state sits
                    // under the opened work's own data. Flag-only
                    // hidden already led with its Retry above, and
                    // proven-adult shows neither.
                    if (!adultHidden && !loading && loadFailed) {
                        item(key = "error", contentType = "error") {
                            WorkErrorState(
                                onRetry = { reloadKey++ },
                                modifier = Modifier.padding(top = VerseSpacing.sectionGap),
                            )
                        }
                    }

                    // No match at all, or only a guarded match whose
                    // enrichment stays hidden: either way the honest
                    // state is "no extra info", never a Retry loop.
                    // The manual picker lets the user resolve it by
                    // hand; picking a candidate opens that work's page
                    // with its real id (nothing persists from here).
                    // Flag-only hidden already led with this prompt
                    // above: the picker's candidates are
                    // tier-filtered, and picking one reopens this
                    // page under that work's own proven flag.
                    if (!adultHidden && manualRecovery) {
                        item(key = "no_match", contentType = "no_match") {
                            WorkManualMatchPrompt(
                                onFindClick = { showManualMatch = true },
                                modifier = Modifier.padding(top = VerseSpacing.sectionGap),
                            )
                        }
                    }

                    item(key = "facts", contentType = "facts") {
                        if (adultHidden) return@item
                        WorkFactsCard(
                            facts = buildList {
                                add(
                                    WorkFact(
                                        label = stringResource(MR.strings.title),
                                        value = displayTitle,
                                    ),
                                )
                                add(
                                    WorkFact(
                                        label = stringResource(MR.strings.verse_work_type),
                                        value = workTypeLabel(displayType),
                                    ),
                                )
                                workFormatLabel(trustedMetadata?.format)?.let { format ->
                                    add(
                                        WorkFact(
                                            label = stringResource(MR.strings.verse_work_format),
                                            value = format,
                                        ),
                                    )
                                }
                                displayStatus?.let { status ->
                                    add(
                                        WorkFact(
                                            label = stringResource(MR.strings.status),
                                            value = status,
                                        ),
                                    )
                                }
                                displayYear?.let { workYear ->
                                    add(
                                        WorkFact(
                                            label = stringResource(MR.strings.verse_work_year),
                                            value = workYear.toString(),
                                        ),
                                    )
                                }
                                val otherTitles = displayVariants
                                    .filter { it.isNotBlank() && !it.equals(displayTitle, ignoreCase = true) }
                                    .take(2)
                                if (otherTitles.isNotEmpty()) {
                                    add(
                                        WorkFact(
                                            label = stringResource(MR.strings.verse_work_also_known_as),
                                            value = otherTitles.joinToString(" · "),
                                        ),
                                    )
                                }
                            },
                        )
                    }

                    if (!adultHidden && trustedMetadata?.related.orEmpty().isNotEmpty()) {
                        item(key = "franchise", contentType = "franchise") {
                            WorkFranchiseSection(
                                metadata = trustedMetadata,
                                // Same destination as Related: that work's
                                // page. One tap behavior everywhere.
                                onFranchiseClick = openWorkPage,
                                selfTitle = title,
                                selfCoverUrl = coverUrl,
                            )
                        }
                    }

                    if (!adultHidden && trustedMetadata?.characters.orEmpty().isNotEmpty()) {
                        item(key = "characters", contentType = "characters") {
                            WorkCharactersSection(metadata = trustedMetadata)
                        }
                    }

                    if (!adultHidden && trustedMetadata?.related.orEmpty().isNotEmpty()) {
                        item(key = "related", contentType = "related") {
                            WorkRelatedSection(
                                metadata = trustedMetadata,
                                onRelatedClick = openWorkPage,
                            )
                        }
                    }

                    item(key = "social", contentType = "social") {
                        // Flag-only hidden keeps the honest
                        // unavailable state (no confident id, so no
                        // writes), but not a second Retry: after a
                        // failed load the error state's Retry above
                        // is the screen's one Retry, and it re-runs
                        // identity resolution, which re-runs the
                        // ratings load with it. The section offers
                        // its own Retry only for a Jikan-only
                        // identity, where no error state exists and
                        // Retry is how AniList gets retried once its
                        // cooldown has passed.
                        if (provenAdultHidden) return@item
                        VerseSocialSection(
                            ratingState = displayRatingState,
                            isSignedIn = verseSignedIn,
                            lists = verseLists,
                            ratingsAvailable = confidentAnilistId != null || loading,
                            ratingsRetryable = jikanOnlyIdentity,
                            // A failed metadata load is transient:
                            // the section says load-failed (the
                            // screen error state's Retry above
                            // stays the one Retry), never the
                            // terminal unavailable copy.
                            ratingsLoadFailed = loadFailed,
                            onRetryRatings = {
                                // Retry re-runs identity resolution
                                // and the ratings load together.
                                reloadKey++
                                ratingsReloadKey++
                            },
                            loadGeneration = socialLoadGeneration,
                            onRate = { score, reaction ->
                                // No confident id: zero writes.
                                val tapIdentity = confidentAnilistId
                                    ?: return@VerseSocialSection
                                // Capture the rating token at tap
                                // time: identity and this tap's
                                // sequence. The completion and the
                                // rollback below apply only while
                                // the token is still current, so a
                                // stale landing can never
                                // overwrite a newer tap's rating
                                // state. A reload landing mid-write
                                // does not stale the token: the
                                // reload merges this tap's
                                // selection into its fetch, and
                                // this write's outcome (refetch
                                // on success, baseline on
                                // failure) is still the truth
                                // that settles it.
                                val tapSequence = ++ratingTapGeneration
                                // Claim the repository sequence
                                // at tap time too: it orders the
                                // server writes last-tapped-wins,
                                // where the token above only
                                // orders this screen's state.
                                val repository = Injekt.get<VerseSocialRepository>()
                                val sequence = repository.claimRatingSequence(
                                    title = title,
                                    isAnime = isAnime,
                                    anilistId = tapIdentity,
                                )
                                val tapAccountId =
                                    Injekt.get<VerseAuthManager>().currentUser?.id
                                ratingFailedTap = 0
                                ratingCancelledTap = 0
                                // A new claim supersedes any
                                // pending failure toast: only
                                // the latest tap earns feedback.
                                ratingPendingFailureToastTap = 0
                                ratingPendingFailureToastIdentity = null
                                ratingPendingFailureToastGeneration = 0
                                ratingPendingFailureToastAccountId = null
                                // Capture re-keys on identity or
                                // account change. After an
                                // account swap without a reload
                                // the on-screen score is the
                                // previous account's, while the
                                // local store was cleared at
                                // sign-out, so the new account's
                                // confirmed baseline is the
                                // aggregate with no personal
                                // rating. The clear applies on
                                // any account change, even when
                                // the baseline slot holds another
                                // identity. One truth survives
                                // the clear: this account's own
                                // landed record. A write of this
                                // account may have landed while
                                // its handler's baseline advance
                                // was blocked and the screen may
                                // show a newer tap's optimistic
                                // score over it, so the re-key
                                // absorbs the record — score,
                                // reaction, and its sequence as
                                // the watermark — instead of
                                // clearing past a landing the
                                // server and local store hold.
                                val landedForAccount = repository.landedRatingFor(
                                    title = title,
                                    isAnime = isAnime,
                                    anilistId = tapIdentity,
                                    accountId = tapAccountId,
                                )
                                if (ratingBaselineIdentity != tapIdentity ||
                                    ratingBaselineAccountId != tapAccountId
                                ) {
                                    val accountChanged =
                                        ratingBaselineAccountId != tapAccountId
                                    ratingBaselineIdentity = tapIdentity
                                    ratingBaselineAccountId = tapAccountId
                                    ratingBaseline = when {
                                        landedForAccount != null -> ratingState?.copy(
                                            myScore = landedForAccount.score,
                                            myReaction = landedForAccount.reaction,
                                        )

                                        accountChanged -> ratingState?.copy(
                                            myScore = null,
                                            myReaction = null,
                                        )

                                        else -> ratingState
                                    }
                                    ratingBaselineTap = tapSequence - 1
                                    ratingBaselineSequence = landedForAccount?.sequence ?: 0L
                                }
                                // The confirmed baseline rides
                                // along so a landed PUT whose
                                // refetch fails presents its
                                // aggregate with the saved
                                // score instead of load-failed.
                                val previousState = ratingBaseline
                                    .takeIf {
                                        ratingBaselineIdentity == tapIdentity &&
                                            ratingBaselineAccountId == tapAccountId
                                    }
                                // Optimistic: show the tap at once, roll back
                                // and say so if saving fails. Clearing both
                                // values removes the rating for real.
                                val previous = ratingState
                                if (previous != null) {
                                    ratingState = previous.copy(
                                        myScore = score,
                                        myReaction = reaction,
                                    )
                                }
                                val rateEntered = AtomicBoolean(false)
                                val rateJob = scope.launch {
                                    rateEntered.set(true)
                                    val result = repository.rate(
                                        title = title,
                                        isAnime = isAnime,
                                        anilistId = tapIdentity,
                                        score = score,
                                        reaction = reaction,
                                        sequence = sequence,
                                        previousState = previousState,
                                    )
                                    // Two sequential reads, not
                                    // one atomic snapshot: the
                                    // token is evaluated once at
                                    // landing and governs state
                                    // application; feedback below
                                    // re-reads both values.
                                    val tokenCurrent =
                                        currentConfidentAnilistId == tapIdentity &&
                                            ratingTapGeneration == tapSequence
                                    when (result) {
                                        is VerseRateResult.Success -> {
                                            // The baseline re-keys to
                                            // the account the PUT
                                            // actually wrote for.
                                            val baselineIdentityMatches =
                                                ratingBaselineIdentity == tapIdentity
                                            var advanced = false
                                            if (baselineIdentityMatches &&
                                                (
                                                    tapSequence >= ratingBaselineTap ||
                                                        sequence > ratingBaselineSequence
                                                    )
                                            ) {
                                                ratingBaseline = result.state
                                                ratingBaselineAccountId = result.accountId
                                                ratingBaselineTap = maxOf(
                                                    ratingBaselineTap,
                                                    tapSequence,
                                                )
                                                ratingBaselineSequence = maxOf(
                                                    ratingBaselineSequence,
                                                    sequence,
                                                )
                                                advanced = true
                                            }
                                            val baselineSnapshot = ratingBaseline
                                            val baselineAccountSnapshot =
                                                ratingBaselineAccountId
                                            // Paint while the token is
                                            // current — or while the
                                            // latest tap already
                                            // settled Failed and this
                                            // landing just advanced
                                            // the baseline past the
                                            // rollback paint — or while
                                            // the latest tap was
                                            // cancelled before its
                                            // write started, whose
                                            // optimistic paint this
                                            // landing's truth replaces.
                                            val repaintAfterFailure = advanced &&
                                                currentConfidentAnilistId == tapIdentity &&
                                                ratingTapGeneration == ratingFailedTap
                                            val repaintAfterCancelled =
                                                currentConfidentAnilistId == tapIdentity &&
                                                    ratingTapGeneration == ratingCancelledTap
                                            // An account swap since
                                            // the tap makes the landed
                                            // personal score the
                                            // previous account's:
                                            // paint the aggregate
                                            // with it cleared (the
                                            // local store was cleared
                                            // at sign-out).
                                            val accountCurrent =
                                                Injekt.get<VerseAuthManager>()
                                                    .currentUser?.id == result.accountId
                                            // The cancelled branch
                                            // paints the baseline when
                                            // a newer landing already
                                            // advanced it past this
                                            // tap (this handler did
                                            // not advance it): this
                                            // tap's older refetch
                                            // would regress the
                                            // settled score. Mirrors
                                            // the screen models'
                                            // guard, so the invariant
                                            // does not rest on
                                            // main-thread atomicity
                                            // alone.
                                            val paintState = if (advanced ||
                                                !baselineIdentityMatches
                                            ) {
                                                if (accountCurrent) {
                                                    result.state
                                                } else {
                                                    result.state.copy(
                                                        myScore = null,
                                                        myReaction = null,
                                                    )
                                                }
                                            } else if (Injekt.get<VerseAuthManager>()
                                                    .currentUser?.id == baselineAccountSnapshot
                                            ) {
                                                baselineSnapshot
                                            } else {
                                                baselineSnapshot?.copy(
                                                    myScore = null,
                                                    myReaction = null,
                                                )
                                            }
                                            var painted = false
                                            if (tokenCurrent ||
                                                repaintAfterFailure ||
                                                repaintAfterCancelled
                                            ) {
                                                painted = true
                                                ratingState = paintState
                                                ratingStateIdentity = tapIdentity
                                                if (result.state.aggregateStale &&
                                                    tokenCurrent &&
                                                    accountCurrent
                                                ) {
                                                    // One guarded refetch
                                                    // replaces the stale
                                                    // aggregate the UI
                                                    // suppresses meanwhile.
                                                    scope.launch {
                                                        val refreshed = repository.ratingState(
                                                            title,
                                                            isAnime,
                                                            tapIdentity,
                                                        )
                                                        if (!refreshed.loadFailed &&
                                                            currentConfidentAnilistId == tapIdentity &&
                                                            ratingBaselineAccountId == result.accountId &&
                                                            Injekt.get<VerseAuthManager>()
                                                                .currentUser?.id == result.accountId &&
                                                            ratingTapGeneration == tapSequence
                                                        ) {
                                                            ratingBaseline = refreshed
                                                            ratingBaselineTap = tapSequence
                                                            ratingState = refreshed
                                                            ratingStateIdentity = tapIdentity
                                                        }
                                                    }
                                                }
                                            }
                                            if (painted) {
                                                replayPendingFailureToast(tapIdentity)
                                            } else {
                                                // The paint gate stayed
                                                // shut (another
                                                // identity's tap
                                                // superseded the
                                                // generation): if this
                                                // identity still
                                                // skeletons with its
                                                // flight drained, the
                                                // bounded re-read
                                                // paints settled truth
                                                // instead of wedging.
                                                launchRereadIfSkeletonWedged(tapIdentity)
                                            }
                                        }

                                        is VerseRateResult.Superseded -> {
                                            // Silent: the newer tap
                                            // owns the UI and its
                                            // feedback. A landed
                                            // write advances the
                                            // confirmed baseline —
                                            // and repaints it when
                                            // the newer tap already
                                            // settled Failed, whose
                                            // rollback painted the
                                            // baseline from before
                                            // this landing. The
                                            // repaint also runs for
                                            // a write that never
                                            // landed: when the failed
                                            // tap is the last word,
                                            // this silent settlement
                                            // is the final flight,
                                            // and a reload fetch
                                            // blocked by it will
                                            // not run again — so an
                                            // account swap since
                                            // the rollback must
                                            // still clear the
                                            // previous account's
                                            // score here.
                                            if (result.landed &&
                                                ratingBaselineIdentity == tapIdentity &&
                                                (
                                                    tapSequence >= ratingBaselineTap ||
                                                        sequence > ratingBaselineSequence
                                                    )
                                            ) {
                                                val base = ratingBaseline ?: VerseWorkRatingState()
                                                ratingBaseline = base.copy(
                                                    myScore = result.score,
                                                    myReaction = result.reaction,
                                                )
                                                ratingBaselineAccountId = result.accountId
                                                ratingBaselineTap = maxOf(
                                                    ratingBaselineTap,
                                                    tapSequence,
                                                )
                                                ratingBaselineSequence = maxOf(
                                                    ratingBaselineSequence,
                                                    sequence,
                                                )
                                            }
                                            // Terminal repaint only
                                            // when this settlement
                                            // leaves no tap in
                                            // flight: a newer tap
                                            // still flying owns the
                                            // UI and paints its own
                                            // outcome. When the
                                            // baseline slot holds
                                            // another identity, the
                                            // repaint paints this
                                            // work's landed truth —
                                            // the record for the
                                            // current account over
                                            // the tap-time
                                            // predecessor — instead
                                            // of leaving the previous
                                            // account's paint up.
                                            if (currentConfidentAnilistId == tapIdentity &&
                                                repository.ratingFetchGuard(
                                                    title,
                                                    isAnime,
                                                    tapIdentity,
                                                ).inFlightTaps == 0
                                            ) {
                                                val currentAccountId =
                                                    Injekt.get<VerseAuthManager>()
                                                        .currentUser?.id
                                                ratingState = if (
                                                    ratingBaselineIdentity == tapIdentity
                                                ) {
                                                    if (ratingBaselineAccountId ==
                                                        currentAccountId
                                                    ) {
                                                        ratingBaseline
                                                    } else {
                                                        ratingBaseline?.copy(
                                                            myScore = null,
                                                            myReaction = null,
                                                        )
                                                    }
                                                } else {
                                                    val landedForCurrent =
                                                        repository.landedRatingFor(
                                                            title = title,
                                                            isAnime = isAnime,
                                                            anilistId = tapIdentity,
                                                            accountId = currentAccountId,
                                                        )
                                                    when {
                                                        landedForCurrent != null ->
                                                            previousState?.copy(
                                                                myScore = landedForCurrent.score,
                                                                myReaction =
                                                                landedForCurrent.reaction,
                                                            )

                                                        tapAccountId == currentAccountId ->
                                                            previousState

                                                        else -> previousState?.copy(
                                                            myScore = null,
                                                            myReaction = null,
                                                        )
                                                    }
                                                }
                                                ratingStateIdentity = tapIdentity
                                                replayPendingFailureToast(tapIdentity)
                                            }
                                        }

                                        is VerseRateResult.Failed -> {
                                            // The landed snapshot
                                            // applies to the
                                            // baseline even when a
                                            // newer tap owns the UI
                                            // (its rollback needs
                                            // the landing); the
                                            // rollback paint and
                                            // toast stay token-gated,
                                            // and a cancelled latest
                                            // tap makes this
                                            // settlement terminal.
                                            // An older tap may have
                                            // landed while this
                                            // failure settled: apply
                                            // the landed snapshot
                                            // recorded at PUT time
                                            // first, so the
                                            // rollback paints what
                                            // the server holds.
                                            val landed = result.landed
                                            val writeAccountId = result.accountId
                                            if (ratingBaselineIdentity == tapIdentity) {
                                                if (ratingBaselineAccountId == writeAccountId) {
                                                    if (landed != null &&
                                                        landed.sequence > ratingBaselineSequence
                                                    ) {
                                                        val base = ratingBaseline
                                                            ?: VerseWorkRatingState()
                                                        ratingBaseline = base.copy(
                                                            myScore = landed.score,
                                                            myReaction = landed.reaction,
                                                        )
                                                        ratingBaselineSequence = landed.sequence
                                                    }
                                                } else if (landed != null &&
                                                    landed.sequence >= ratingBaselineSequence
                                                ) {
                                                    // The baseline
                                                    // belongs to
                                                    // another account
                                                    // than the write:
                                                    // re-key its score
                                                    // to the write
                                                    // account's
                                                    // confirmed rating
                                                    // — only when that
                                                    // rating is at
                                                    // least as new as
                                                    // the baseline
                                                    // watermark. An
                                                    // older landed
                                                    // snapshot must
                                                    // not overwrite a
                                                    // newer landing's
                                                    // baseline: later
                                                    // paints adjusting
                                                    // it against the
                                                    // current account
                                                    // would clear the
                                                    // score the server
                                                    // and local store
                                                    // hold.
                                                    val base = ratingBaseline
                                                        ?: VerseWorkRatingState()
                                                    ratingBaseline = base.copy(
                                                        myScore = landed.score,
                                                        myReaction = landed.reaction,
                                                    )
                                                    ratingBaselineAccountId = writeAccountId
                                                    ratingBaselineSequence = landed.sequence
                                                }
                                            }
                                            if (tokenCurrent) {
                                                ratingFailedTap = tapSequence
                                            }
                                            // Roll back to this
                                            // write's confirmed
                                            // baseline. When the
                                            // baseline slot was
                                            // re-keyed to another
                                            // identity mid-flight,
                                            // the tap-time capture
                                            // is the truth for this
                                            // tap, re-keyed to the
                                            // write account's
                                            // confirmed rating when
                                            // the write went to
                                            // another account than
                                            // the claim. The paint
                                            // adjusts against the
                                            // account the confirmed
                                            // state belongs to —
                                            // the baseline's own
                                            // when it is baseline-
                                            // derived (the re-key
                                            // above may have been
                                            // skipped for a newer
                                            // baseline), the write
                                            // account for the
                                            // tap-time fallback —
                                            // so a swap since the
                                            // write clears the
                                            // personal score.
                                            val confirmed = if (
                                                ratingBaselineIdentity == tapIdentity
                                            ) {
                                                ratingBaseline
                                            } else if (writeAccountId == tapAccountId) {
                                                previousState?.let { captured ->
                                                    if (landed != null) {
                                                        captured.copy(
                                                            myScore = landed.score,
                                                            myReaction = landed.reaction,
                                                        )
                                                    } else {
                                                        captured
                                                    }
                                                }
                                            } else {
                                                previousState?.copy(
                                                    myScore = landed?.score,
                                                    myReaction = landed?.reaction,
                                                )
                                            }
                                            val terminalRepaint = !tokenCurrent &&
                                                currentConfidentAnilistId == tapIdentity &&
                                                ratingTapGeneration == ratingCancelledTap &&
                                                repository.ratingFetchGuard(
                                                    title,
                                                    isAnime,
                                                    tapIdentity,
                                                ).inFlightTaps == 0
                                            val confirmedAccountId = if (
                                                ratingBaselineIdentity == tapIdentity
                                            ) {
                                                ratingBaselineAccountId
                                            } else {
                                                writeAccountId
                                            }
                                            var painted = false
                                            if (tokenCurrent || terminalRepaint) {
                                                painted = true
                                                ratingState = if (
                                                    Injekt.get<VerseAuthManager>()
                                                        .currentUser?.id == confirmedAccountId
                                                ) {
                                                    confirmed
                                                } else {
                                                    confirmed?.copy(
                                                        myScore = null,
                                                        myReaction = null,
                                                    )
                                                }
                                                ratingStateIdentity = tapIdentity
                                            }
                                            // Feedback follows the
                                            // tap-time identity:
                                            // dropped when the
                                            // identity changed or a
                                            // newer tap superseded
                                            // this one, so the
                                            // failure is never
                                            // attributed to the
                                            // work now on screen.
                                            // The identity and the
                                            // tap generation are two
                                            // sequential reads, not
                                            // one atomic snapshot,
                                            // and the toast posts
                                            // after them — a change
                                            // landing after both
                                            // checks pass can still
                                            // see this generic
                                            // message. That
                                            // post-check window is
                                            // the bound; the
                                            // rollback above used
                                            // the token evaluated at
                                            // landing.
                                            val landingIdentity = currentConfidentAnilistId
                                            // Feedback belongs to the
                                            // write's account: a swap
                                            // since the write makes
                                            // this failure the
                                            // previous account's, and
                                            // the auth reload already
                                            // owns the screen — the
                                            // toast is dropped rather
                                            // than fired under the
                                            // new account.
                                            val accountStillWriteAccount =
                                                Injekt.get<VerseAuthManager>()
                                                    .currentUser?.id == writeAccountId
                                            if (landingIdentity == tapIdentity &&
                                                ratingTapGeneration == tapSequence
                                            ) {
                                                if (accountStillWriteAccount) {
                                                    context.toast(ratingFailedText)
                                                }
                                            } else if (!painted &&
                                                landingIdentity == tapIdentity &&
                                                accountStillWriteAccount &&
                                                repository.currentRatingSequence(
                                                    title,
                                                    isAnime,
                                                    tapIdentity,
                                                ) == sequence
                                            ) {
                                                // Skeleton wedge
                                                // window: this
                                                // identity's latest
                                                // write failed while
                                                // its section
                                                // skeletons (or a
                                                // load just painted
                                                // truth) and another
                                                // identity's tap
                                                // superseded the
                                                // generation, so the
                                                // paint gate stayed
                                                // shut. The failure is
                                                // still this work's
                                                // latest word: record
                                                // the marker so the
                                                // truth paint replays
                                                // its toast once on
                                                // this work. The
                                                // sequence re-check
                                                // keeps a newer claim
                                                // for this identity
                                                // from being
                                                // superseded by a
                                                // stale marker.
                                                if (ratingPendingFailureToastTap == 0) {
                                                    ratingPendingFailureToastTap = tapSequence
                                                    ratingPendingFailureToastIdentity =
                                                        tapIdentity
                                                    ratingPendingFailureToastGeneration =
                                                        ratingTapGeneration
                                                    ratingPendingFailureToastAccountId =
                                                        writeAccountId
                                                    if (ratingState != null &&
                                                        ratingStateIdentity == tapIdentity
                                                    ) {
                                                        // Truth is
                                                        // already on
                                                        // screen: replay
                                                        // now instead of
                                                        // waiting for a
                                                        // paint that
                                                        // already landed.
                                                        replayPendingFailureToast(tapIdentity)
                                                    }
                                                }
                                            }
                                            if (!painted) {
                                                launchRereadIfSkeletonWedged(tapIdentity)
                                            }
                                        }
                                    }
                                }
                                rateJob.invokeOnCompletion {
                                    // A job cancelled before its
                                    // body started runs neither
                                    // rate() nor its finally:
                                    // settle the claimed tap
                                    // here so its in-flight
                                    // count cannot leak.
                                    // Settlement is idempotent,
                                    // so the normal path's
                                    // second settle no-ops. A
                                    // tap that never entered
                                    // rate() never wrote: mark
                                    // it cancelled (the
                                    // baseline is truth for
                                    // it) and, when this
                                    // settlement drains the
                                    // last flight, repaint
                                    // confirmed truth over its
                                    // optimistic paint.
                                    repository.settleRatingTapIfUnsettled(
                                        title = title,
                                        isAnime = isAnime,
                                        anilistId = tapIdentity,
                                        sequence = sequence,
                                    )
                                    if (!rateEntered.get()) {
                                        if (ratingTapGeneration == tapSequence) {
                                            ratingCancelledTap = tapSequence
                                        }
                                        val generationSnapshot = ratingTapGeneration
                                        if (repository.ratingFetchGuard(
                                                title,
                                                isAnime,
                                                tapIdentity,
                                            ).inFlightTaps == 0 &&
                                            currentConfidentAnilistId == tapIdentity &&
                                            ratingTapGeneration == generationSnapshot
                                        ) {
                                            val currentAccountId =
                                                Injekt.get<VerseAuthManager>()
                                                    .currentUser?.id
                                            ratingState = if (
                                                ratingBaselineIdentity == tapIdentity
                                            ) {
                                                if (ratingBaselineAccountId ==
                                                    currentAccountId
                                                ) {
                                                    ratingBaseline
                                                } else {
                                                    ratingBaseline?.copy(
                                                        myScore = null,
                                                        myReaction = null,
                                                    )
                                                }
                                            } else {
                                                val landedForCurrent =
                                                    repository.landedRatingFor(
                                                        title = title,
                                                        isAnime = isAnime,
                                                        anilistId = tapIdentity,
                                                        accountId = currentAccountId,
                                                    )
                                                when {
                                                    landedForCurrent != null ->
                                                        previousState?.copy(
                                                            myScore = landedForCurrent.score,
                                                            myReaction =
                                                            landedForCurrent.reaction,
                                                        )

                                                    tapAccountId == currentAccountId ->
                                                        previousState

                                                    else -> previousState?.copy(
                                                        myScore = null,
                                                        myReaction = null,
                                                    )
                                                }
                                            }
                                            ratingStateIdentity = tapIdentity
                                            replayPendingFailureToast(tapIdentity)
                                        }
                                    }
                                }
                            },
                            onAddToList = { listId ->
                                val tapIdentity = confidentAnilistId
                                    ?: return@VerseSocialSection
                                scope.launch {
                                    val added = Injekt.get<VerseSocialRepository>().addToList(
                                        listId = listId,
                                        title = title,
                                        isAnime = isAnime,
                                        anilistId = tapIdentity,
                                    )
                                    if (currentConfidentAnilistId == tapIdentity) {
                                        context.toast(
                                            if (added) addedToListText else listFailedText,
                                        )
                                    }
                                }
                            },
                            onCreateListAndAdd = { listTitle, visibility ->
                                val tapIdentity = confidentAnilistId
                                    ?: return@VerseSocialSection
                                scope.launch {
                                    val repository = Injekt.get<VerseSocialRepository>()
                                    val listId = repository.createList(
                                        title = listTitle,
                                        visibility = visibility,
                                    )
                                    if (listId == null) {
                                        if (currentConfidentAnilistId == tapIdentity) {
                                            context.toast(listFailedText)
                                        }
                                        return@launch
                                    }
                                    val added = repository.addToList(
                                        listId = listId,
                                        title = title,
                                        isAnime = isAnime,
                                        anilistId = tapIdentity,
                                    )
                                    verseLists = repository.myLists()
                                    if (currentConfidentAnilistId == tapIdentity) {
                                        context.toast(
                                            if (added) addedToListText else listFailedText,
                                        )
                                    }
                                }
                            },
                            onSignInClick = { navigator.push(VerseProfileScreen()) },
                        )
                    }
                }
            }
        }

        if (showManualMatch) {
            ManualMatchDialog(
                candidates = manualCandidates,
                loadFailed = manualLoadFailed,
                initialQuery = manualQuery,
                onSearchQuery = { manualQuery = it },
                onCandidateClick = { candidate ->
                    showManualMatch = false
                    // This page has no library entry to persist to:
                    // the pick navigates to the real work's page.
                    navigator.replace(
                        WorkDetailsScreen(
                            anilistId = candidate.anilistId,
                            title = candidate.title,
                            type = candidate.type,
                            coverUrl = candidate.coverUrl,
                            year = candidate.year,
                            titleVariants = candidate.titleVariants,
                            navIsAdult = candidate.isAdult,
                        ),
                    )
                },
                onRetry = { manualReloadKey++ },
                onDismissRequest = { showManualMatch = false },
                // While the title is tier-hidden the picker field
                // must not prefill the real title; the search still
                // runs on it behind the scenes until the user
                // types their own query (then it is theirs to see).
                maskQuery = adultHidden && manualQuery == title,
            )
        }

        if (showTierDialog) {
            ContentTierDialog(onDismiss = { showTierDialog = false })
        }
    }
}

/**
 * True when the Share/AniList pair stacks: the equal halves survive
 * only where both labels fit three lines with no word broken at
 * the half width. Share alone (no confident AniList id) already
 * spans the row, and an unbounded row (no call site has one) keeps
 * the halves.
 */
private fun workDetailsActionsStacked(
    measurer: TextMeasurer,
    density: Density,
    layoutDirection: LayoutDirection,
    labelStyle: TextStyle,
    shareLabel: String,
    anilistLabel: String?,
    rowWidth: Dp,
): Boolean {
    if (anilistLabel == null || !rowWidth.isFinite) return false
    val rowPx = with(density) { rowWidth.roundToPx() }
    // VerseSecondaryButton chrome around the label: M3 horizontal
    // padding on both sides, the 20dp icon, and its spacer.
    val chromePx = with(density) { (24.dp * 2 + 20.dp + VerseSpacing.sm).roundToPx() }
    val gapPx = with(density) { VerseSpacing.sm.roundToPx() }
    val halfAvailPx = (rowPx - gapPx) / 2 - chromePx
    fun fits(text: String): Boolean {
        return workDetailsLabelFits(
            measurer,
            density,
            layoutDirection,
            text,
            labelStyle,
            halfAvailPx,
            3,
        )
    }
    return !(fits(shareLabel) && fits(anilistLabel))
}

/**
 * True when [text] fits [maxWidthPx] in at most [maxLines] lines
 * with no word broken: the wrapped line count bounds the height,
 * and the widest unbreakable segment (split after spaces, hyphens
 * and slashes, where line breaking may split) covers mid-word
 * breaks the line count hides. Scripts without spaces read as one
 * segment and fail safe toward stacking.
 */
private fun workDetailsLabelFits(
    measurer: TextMeasurer,
    density: Density,
    layoutDirection: LayoutDirection,
    text: String,
    style: TextStyle,
    maxWidthPx: Int,
    maxLines: Int,
): Boolean {
    if (maxWidthPx <= 0) return false
    val layout = measurer.measure(
        text = AnnotatedString(text),
        style = style,
        constraints = Constraints(maxWidth = maxWidthPx),
        layoutDirection = layoutDirection,
        density = density,
    )
    if (layout.lineCount > maxLines) return false
    return text.split(WORK_DETAILS_SEGMENT_REGEX).all { segment ->
        val word = segment.trimEnd()
        word.isEmpty() ||
            measurer.measure(
                text = AnnotatedString(word),
                style = style,
                softWrap = false,
                layoutDirection = layoutDirection,
                density = density,
            ).size.width <= maxWidthPx
    }
}

/** Split points for unbreakable segments: after space, hyphen, slash. */
private val WORK_DETAILS_SEGMENT_REGEX = Regex("(?<=[\\s\\-/])")

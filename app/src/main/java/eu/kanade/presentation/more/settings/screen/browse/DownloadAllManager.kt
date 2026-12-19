package eu.kanade.presentation.more.settings.screen.browse

import android.app.Application
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import androidx.core.content.pm.PackageInfoCompat
import eu.kanade.domain.base.BasePreferences
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.extension.InstallStep
import eu.kanade.tachiyomi.extension.InstallTierGate
import eu.kanade.tachiyomi.extension.anime.AnimeExtensionManager
import eu.kanade.tachiyomi.extension.anime.model.AnimeExtension
import eu.kanade.tachiyomi.extension.anime.util.AnimeExtensionLoader
import eu.kanade.tachiyomi.extension.manga.MangaExtensionManager
import eu.kanade.tachiyomi.extension.manga.model.MangaExtension
import eu.kanade.tachiyomi.extension.manga.util.MangaExtensionLoader
import eu.kanade.tachiyomi.util.system.isMainProcess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import logcat.LogPriority
import mihon.data.extension.anime.service.AnimeExtensionStoreService
import mihon.data.extension.manga.service.MangaExtensionStoreService
import mihon.domain.communitystore.CommunityStoreCatalog
import mihon.domain.communitystore.CommunityStoreMatcher
import mihon.domain.communitystore.model.CommunityStore
import mihon.domain.extension.anime.interactor.AddAnimeExtensionStore
import mihon.domain.extension.anime.interactor.GetAnimeExtensionStores
import mihon.domain.extension.manga.interactor.AddMangaExtensionStore
import mihon.domain.extension.manga.interactor.GetMangaExtensionStores
import mihon.domain.extension.manga.model.MangaContentTier
import tachiyomi.core.common.util.system.logcat
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * App-scoped runner for every sources-room install: "Download all
 * sources", one store, or one extension. It lives outside any
 * screen, so leaving the Sources room never cancels the downloads;
 * the room simply observes the flows below and shows the [summary]
 * when the user comes back. Every run ends in a clean state:
 * progress, installing flags and the plan are always reset, even
 * when a store or an extension fails.
 *
 * Curation rule (what one tap installs):
 * - Stores: only the catalog's recommended stores — self-hosted
 *   stores (the user's own server) and the amrkmn/x mirror (a backup
 *   copy of Yuzono, same packages) are excluded.
 * - Per store: at most [MAX_EXTENSIONS_PER_STORE] extensions the
 *   user's content tier allows, ranked by language match with the
 *   user's enabled languages first, then alphabetically.
 * - Packages are deduplicated across stores, and already-installed
 *   extensions are skipped. Everything else stays one tap away in
 *   the store's own list.
 */
object DownloadAllManager {

    const val MAX_EXTENSIONS_PER_STORE = 12

    /** Backup copy of the Yuzono anime store; never a download target. */
    const val MIRROR_STORE_ID = "amrkmn-x-anime"

    /**
     * One extension install may take at most this long before it counts as
     * failed. Shared with the extension management screens, whose installs
     * run through the same claim mechanism and must settle within the
     * same bound instead of hanging on a silent installer. The value
     * lives in [InstallTierGate] so the installer services' watchdog
     * enforces the same bound service-side.
     */
    const val INSTALL_TIMEOUT_MS = InstallTierGate.INSTALL_TIMEOUT_MS

    /**
     * How long a Stop/timeout settle waits for a LEGACY
     * installer entry (no service watchdog) to settle before
     * running its landed witness: the entry settles on the
     * user's prompt tap, and witnessing before it settles
     * would count a package that lands a moment later as
     * not installed. Service entries wait for their own
     * watchdog deadline instead (see
     * [awaitEntrySettleForWitness]).
     */
    private const val LEGACY_WITNESS_WAIT_MS = 20 * 1000L

    /**
     * How long a stopped run waits, after the installer
     * entry settles, for the claim owner's settle to record
     * its outcome: the owner's release follows the entry's
     * terminal step synchronously, so this only covers the
     * scheduling gap.
     */
    private const val SETTLED_OUTCOME_WAIT_MS = 5 * 1000L

    /**
     * How long a management-screen collector timeout polls
     * the landed witness before settling Failed: the
     * installer watchdog shares the collector's bound, so
     * its settle can land the package just after the
     * collector gives up.
     */
    private const val MANAGEMENT_WITNESS_WAIT_MS = 5 * 1000L

    /** Poll interval for the Stop settle wait. */
    private const val STOP_WITNESS_POLL_MS = 200L

    /** One store-index fetch may take at most this long before it counts as failed. */
    private const val FETCH_TIMEOUT_MS = 2 * 60 * 1000L

    /** One store-add call may take at most this long before it counts as failed. */
    private const val ENABLE_TIMEOUT_MS = 30 * 1000L

    /** One prefetch index read may take at most this long before the count degrades. */
    private const val PREFETCH_TIMEOUT_MS = 60 * 1000L

    /**
     * How many times an interrupted download-all run may
     * auto-resume after process death before its record is
     * dropped: each resume settles at least the target it
     * died on (or dies on it again), so the cap only ever
     * fires on a target that kills the process repeatedly.
     * The user can always re-tap Download All.
     */
    private const val MAX_RUN_RESUME_ATTEMPTS = 5

    /** A run record older than this is abandoned, not resumed. */
    private const val RUN_RECORD_MAX_AGE_MS = 7L * 24 * 60 * 60 * 1000

    private const val RUN_RECORD_PREFS = "verse_download_all_run"
    private const val KEY_RUN_STARTED_AT = "started_at_ms"
    private const val KEY_RUN_ENABLED_IDS = "enabled_ids"
    private const val KEY_RUN_PLAN_READY = "plan_ready"
    private const val KEY_RUN_REMAINING_MANGA = "remaining_manga"
    private const val KEY_RUN_REMAINING_ANIME = "remaining_anime"
    private const val KEY_RUN_DOWNLOAD_IDS = "download_ids"
    private const val KEY_RUN_INSTALLED = "installed"
    private const val KEY_RUN_FAILED = "failed"
    private const val KEY_RUN_SKIPPED = "skipped_by_content_setting"
    private const val KEY_RUN_RESUME_ATTEMPTS = "resume_attempts"
    private const val KEY_RUN_ENABLING_FAILED = "enabling_failed_ids"
    private const val KEY_RUN_TOKEN = "run_token"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private var downloadJob: Job? = null

    // Bulk runs currently holding the foreground-service
    // guard (download-all + store runs): the service
    // starts with the first and stops with the last.
    private val foregroundRefs = AtomicInteger(0)

    // The live download-all run's persisted record, for
    // process-death resume. Guarded by [recordLock];
    // every mutation persists with commit() before
    // returning, so the record on disk always trails the
    // run by at most the in-flight target.
    private val recordLock = Any()
    private var activeRunRecord: DownloadAllRunRecord? = null

    /**
     * One download-all run, persisted from the tap until
     * the run settles: what remains, what already counted,
     * and the system download ids of targets whose APK
     * download may outlive this process. A user Stop or a
     * finished run clears it; only process death leaves it
     * behind, and the next app start resumes from it.
     */
    private data class DownloadAllRunRecord(
        val runToken: Long,
        val startedAtMs: Long,
        val enabledIds: Set<String>,
        val planReady: Boolean = false,
        val remainingManga: List<String> = emptyList(),
        val remainingAnime: List<String> = emptyList(),
        /** System download ids by "m:<pkg>" / "a:<pkg>". */
        val downloadIds: Map<String, Long> = emptyMap(),
        val installed: Int = 0,
        val failed: Int = 0,
        val skippedByContentSetting: Int = 0,
        val resumeAttempts: Int = 0,
        /**
         * Stores whose enabling failed and has not since
         * succeeded. Kept apart from [failed] (install
         * failures) so a resumed run retrying a store
         * counts it once, and a retry that succeeds
         * un-counts it — the whole interrupted run's
         * accounting, not per-attempt accounting.
         */
        val enablingFailedIds: Set<String> = emptySet(),
    )

    private val _progress = MutableStateFlow<DownloadAllProgress?>(null)
    val progress: StateFlow<DownloadAllProgress?> = _progress.asStateFlow()

    private val _summary = MutableStateFlow<DownloadSummary?>(null)
    val summary: StateFlow<DownloadSummary?> = _summary.asStateFlow()

    private val _installingPkgs = MutableStateFlow<Set<String>>(emptySet())
    val installingPkgs: StateFlow<Set<String>> = _installingPkgs.asStateFlow()

    /** Packages the running download-all still has to install, for honest Queued pills. */
    private val _plannedPkgs = MutableStateFlow<Set<String>>(emptySet())
    val plannedPkgs: StateFlow<Set<String>> = _plannedPkgs.asStateFlow()

    private val _installingStoreIds = MutableStateFlow<Set<String>>(emptySet())
    val installingStoreIds: StateFlow<Set<String>> = _installingStoreIds.asStateFlow()

    private val _enablingIds = MutableStateFlow<Set<String>>(emptySet())
    val enablingIds: StateFlow<Set<String>> = _enablingIds.asStateFlow()

    private val _fetchingStoreIds = MutableStateFlow<Set<String>>(emptySet())
    val fetchingStoreIds: StateFlow<Set<String>> = _fetchingStoreIds.asStateFlow()

    private val _failedPkgs = MutableStateFlow<Set<String>>(emptySet())
    val failedPkgs: StateFlow<Set<String>> = _failedPkgs.asStateFlow()

    private val _failures = MutableStateFlow<Map<String, EnableFailure>>(emptyMap())
    val failures: StateFlow<Map<String, EnableFailure>> = _failures.asStateFlow()

    /** Sides whose first index fetch has finished, so empty reads as failed, not loading. */
    private val _fetchedSides = MutableStateFlow<Set<CommunityStore.Side>>(emptySet())
    val fetchedSides: StateFlow<Set<CommunityStore.Side>> = _fetchedSides.asStateFlow()

    // In-flight installs by package. A package is claimed
    // synchronously at the entry of every install path — before
    // any suspension — so its row disables at once and no second
    // path can start a parallel install of it. The claim owner
    // runs the install; everyone else awaits the owner's real
    // outcome, so summaries never count an install that has not
    // actually finished (or later fails).
    private val installLock = Any()
    private val inFlightInstalls = mutableMapOf<String, CompletableDeferred<Boolean>>()

    // Packages the user cancelled from a management screen
    // while a bulk run owned the install: the bulk settle
    // records no failure for them and the summary counts
    // them neither installed nor failed. Guarded by
    // [installLock]; cleared when a fresh owner claim starts.
    private val userCancelledPkgs = mutableSetOf<String>()

    // Bulk installs currently in flight, by package, so
    // Stop can cancel the installs themselves and not only
    // the run's collector. A map per side: a store run and
    // a download-all can overlap, and Stop must reach every
    // in-flight bulk install, not just the last one started.
    // Guarded by [installLock].
    private val activeMangaInstalls = mutableMapOf<String, MangaExtension.Available>()
    private val activeAnimeInstalls = mutableMapOf<String, AnimeExtension.Available>()

    // Running single-store installs by store id, so a store
    // card's Stop can cancel its run the way download-all's
    // Stop cancels its own. [storeTargets] names each run's
    // current target with the claim generation it captured,
    // so Stop reaches the in-flight install itself — and
    // only an install that run actually owns (see
    // [ClaimOwner]). Guarded by [installLock].
    private val storeJobs = mutableMapOf<String, Job>()
    private val storeRunIds = mutableMapOf<String, Long>()
    private val storeTargets = mutableMapOf<String, RunTarget>()

    private var failedMarkReconciliationStarted = false

    // The download-all run's current install target with
    // the claim generation it captured, so its Stop can
    // note and cancel the in-flight install the run owns —
    // and only that claim: a target the run merely awaits
    // (a manual install that predates the run) is never
    // cancelled by Stop, and a generation mismatch (the
    // claim settled and a fresh manual claim started in
    // the settle-to-clear window) leaves the new claim
    // untouched. Guarded by [installLock].
    private var downloadAllTarget: RunTarget? = null
    private var downloadAllRunId: Long? = null

    // Monotonic ids: every fresh claim takes the next
    // generation and every bulk/store run the next run id,
    // so a Stop can tell the exact claim it targeted from
    // a later claim for the same package. Guarded by
    // [installLock].
    private var nextClaimGeneration = 0L
    private var nextRunId = 0L

    /**
     * Who owns one claim. A run's Stop cancels only a
     * claim whose owner is that run: a store or
     * download-all run that merely awaits a foreign claim
     * (the user's explicit manual install) stops waiting
     * and leaves the install running under its owner.
     */
    sealed interface ClaimOwner {
        data class Bulk(val runId: Long) : ClaimOwner

        data class Store(val storeId: String, val runId: Long) : ClaimOwner

        data object Management : ClaimOwner

        data object Manual : ClaimOwner
    }

    /**
     * One run's current install target: the package, the
     * claim generation captured when the run claimed or
     * started awaiting it, and whether the run owns that
     * claim. Stop cancels only when [owned] and the live
     * claim still carries [generation] under this run.
     */
    private data class RunTarget(
        val pkgName: String,
        val generation: Long,
        val owned: Boolean,
        val runId: Long,
    )

    // Claim ownership by package, beside
    // [inFlightInstalls]: the owner kind and generation
    // of the live claim, written at claim creation and
    // dropped at release. Guarded by [installLock].
    private val claimOwners = mutableMapOf<String, ClaimOwner>()
    private val claimGenerations = mutableMapOf<String, Long>()

    /**
     * One claim-time baseline reading. [Absent] and
     * [Present] are sound witness inputs; [Failed] — the
     * package-manager or archive read threw anything but
     * name-not-found (a package-manager restart, say) —
     * proves nothing and must never read as [Absent]: an
     * update whose baseline read failed still has its old
     * version installed, and absent semantics would count
     * that old version as this claim's landing. Owners of a
     * [Failed] baseline settle Error without dispatching.
     */
    sealed interface BaselineRead {
        data object Absent : BaselineRead

        data class Present(val versionCode: Long) : BaselineRead

        data object Failed : BaselineRead
    }

    /**
     * One package's install claim. The owner runs the install;
     * non-owners await [deferred] for the real outcome. Public so
     * the extension management screens can claim through the same
     * mechanism instead of installing in parallel with a bulk run.
     * The landed witness's baseline — the package's version code
     * at claim time, absent when it was not installed, failed
     * when the read itself failed ([BaselineRead]) — is read
     * on IO (its private-loader archive parsing must never run
     * on the claiming thread, which for a row tap is the main
     * thread), so it arrives through [awaitBaseline]. A package
     * already installed at claim time (an update) proves a fresh
     * landing only when its version code changed — presence
     * alone never does. The owner awaits the baseline before
     * dispatching the install, so the baseline always predates
     * any landing this claim could produce; a synchronous
     * witness read before the baseline lands therefore proves
     * nothing and answers false ([landedVersionProves]).
     */
    class InstallClaim internal constructor(
        val deferred: CompletableDeferred<Boolean>,
        val owner: Boolean,
        private val baselineDeferred: CompletableDeferred<BaselineRead>,
        /** The live claim's generation; a Stop cancels only this exact claim. */
        val generation: Long,
        /** Who owns the live claim (this caller, when [owner]). */
        val ownerKind: ClaimOwner,
        /**
         * The claim's settled tier witness, shared by every
         * [InstallClaim] instance of this claim (owner and
         * awaiters alike) and set at release when the tier
         * gate kept the settle from landing. It lives on
         * the claim objects themselves, so an awaiter still
         * holding this generation reads the witness even
         * after the manager's per-package witness entry is
         * pruned by a fresher claim.
         */
        internal val tierWitness: AtomicBoolean,
    ) {
        /**
         * The claim-time baseline reading, once the IO read
         * lands — bounded: a read that hangs instead of
         * throwing (a wedged package-manager or archive
         * read) answers [BaselineRead.Failed] at
         * [InstallTierGate.BASELINE_TIMEOUT_MS], the same
         * bound the installer services enforce, so no
         * consumer — owner dispatch, settle witness, or a
         * cancelled claim's settle — can wedge on it. The
         * bound lives here, in the one await every
         * consumer shares, so all of them inherit it.
         */
        suspend fun awaitBaseline(): BaselineRead =
            withTimeoutOrNull(InstallTierGate.BASELINE_TIMEOUT_MS) {
                baselineDeferred.await()
            } ?: BaselineRead.Failed

        /**
         * Whether [versionCode] proves this claim's install
         * landed: false while the baseline is still being
         * read (nothing this claim dispatched can have
         * landed yet — the owner awaits the baseline before
         * dispatch) and false on a failed read (it proves
         * nothing), then absent-at-claim or a changed
         * version code.
         */
        fun landedVersionProves(versionCode: Long): Boolean {
            if (!baselineDeferred.isCompleted) return false
            return when (val baseline = baselineDeferred.getCompleted()) {
                BaselineRead.Absent -> true
                is BaselineRead.Present -> versionCode != baseline.versionCode
                BaselineRead.Failed -> false
            }
        }

        /** The baseline once read, or null while the read is still pending. */
        internal fun baselineIfReady(): BaselineRead? =
            if (baselineDeferred.isCompleted) baselineDeferred.getCompleted() else null

        internal val baselineReady: Boolean get() = baselineDeferred.isCompleted
    }

    // Landed-witness baselines by package, captured at claim
    // creation (read on IO) and dropped at release. Guarded
    // by [installLock].
    private val claimBaselines = mutableMapOf<String, CompletableDeferred<BaselineRead>>()

    // Settled claim outcomes by package, written at release
    // so a stopped run can carry its in-flight install's
    // witness outcome into the stopped summary. Cleared when
    // a fresh owner claim starts. Guarded by [installLock].
    private val settledOutcomes = mutableMapOf<String, Boolean>()

    // Baselines of settled claims, kept beside
    // [settledOutcomes] so a stopped run can poll the landed
    // witness after a synchronous settle (a management
    // Cancel settles at the cancel instant while its entry
    // may still land a moment later). Only completed reads
    // are stored: a claim settled while its baseline was
    // still pending (Stop during the read) has no entry
    // here, and its settled poll is skipped — a pending
    // read must never pose as absent-at-claim and prove a
    // pre-existing version landed. Cleared when a fresh
    // owner claim starts. Guarded by [installLock].
    private val settledBaselines = mutableMapOf<String, BaselineRead>()

    // Settled tier-blocked claims by package: the claim
    // generation whose owner settle the tier gate kept
    // from landing, written at release so a non-owner
    // awaiter (a download-all awaiting a store run's
    // claim) counts SkippedByTier instead of Failed —
    // the claim deferred carries only installed/not, so
    // without this witness the tier attribution died
    // with the owner. Generation-tagged: an awaiter
    // counts it only for the exact claim it awaited, so
    // a later claim's settle can never rewrite an
    // earlier awaiter's accounting. Pruned on
    // [settledOutcomes]' lifecycle — removed when a
    // fresh owner claim starts and cleared by any
    // settle that records no tier block — so entries
    // live only beside their settled outcome, never
    // past it. An awaiter of the pruned generation
    // still reads the witness from its own claim
    // object ([InstallClaim.tierWitness], set at the
    // same release), so pruning can never rewrite a
    // live awaiter's accounting. Guarded by
    // [installLock].
    private val settledTierBlocked = mutableMapOf<String, Long>()

    // Live claims' shared tier witnesses by package,
    // beside [claimBaselines]: one holder per claim,
    // handed to every [InstallClaim] instance of that
    // claim and dropped at release (the holder itself
    // lives on in the claim objects awaiters hold).
    // Guarded by [installLock].
    private val claimTierWitnesses = mutableMapOf<String, AtomicBoolean>()

    private fun claimInstall(pkgName: String, ownerKind: ClaimOwner): InstallClaim =
        synchronized(installLock) {
            ensureFailedMarkReconciliation()
            val existing = inFlightInstalls[pkgName]
            if (existing != null) {
                InstallClaim(
                    existing,
                    owner = false,
                    // A live claim always has its baseline
                    // registered beside it; the fallback only
                    // guards a torn read, and a torn read proves
                    // nothing.
                    claimBaselines[pkgName]
                        ?: CompletableDeferred<BaselineRead>().apply {
                            complete(BaselineRead.Failed)
                        },
                    // A torn ownership read matches no Stop
                    // capture (generation -1, a foreign owner
                    // kind), so Stop can never cancel a claim
                    // it cannot identify.
                    generation = claimGenerations[pkgName] ?: -1L,
                    ownerKind = claimOwners[pkgName] ?: ClaimOwner.Management,
                    // The live claim's shared tier witness;
                    // a torn read gets a fresh unset holder
                    // and proves nothing.
                    tierWitness = claimTierWitnesses[pkgName] ?: AtomicBoolean(false),
                )
            } else {
                // A fresh install starts clean: a cancel mark
                // left by an earlier settle must not mute this
                // install's failure recording.
                userCancelledPkgs.remove(pkgName)
                settledOutcomes.remove(pkgName)
                settledBaselines.remove(pkgName)
                // The settled tier witness is pruned with
                // the settled outcome it belongs to: this
                // claim's awaiters match only its own
                // generation, and an awaiter of the pruned
                // generation reads its witness from its
                // claim object instead.
                settledTierBlocked.remove(pkgName)
                val deferred = CompletableDeferred<Boolean>()
                inFlightInstalls[pkgName] = deferred
                // Tag the claim with its owner and the next
                // generation, inside the lock before any
                // suspension: a run's Stop cancels only the
                // exact claim it owns, never a later claim
                // for the same package.
                val generation = ++nextClaimGeneration
                claimGenerations[pkgName] = generation
                claimOwners[pkgName] = ownerKind
                _installingPkgs.update { it + pkgName }
                // Baseline for the landed witness, read on IO
                // before the install starts (the owner awaits
                // it before dispatch): presence at settle time
                // only proves this install landed when the
                // package was absent here or its version
                // changed. The claim itself stays synchronous —
                // the row disables at once — while the archive
                // parsing never touches the claiming thread.
                // A read that throws completes as Failed; a
                // read that hangs is bounded by awaitBaseline,
                // which answers Failed at the shared bound, so
                // no owner wedges here before its timeout.
                val baselineDeferred = CompletableDeferred<BaselineRead>()
                claimBaselines[pkgName] = baselineDeferred
                val tierWitness = AtomicBoolean(false)
                claimTierWitnesses[pkgName] = tierWitness
                scope.launch { baselineDeferred.complete(readBaseline(pkgName)) }
                InstallClaim(
                    deferred,
                    owner = true,
                    baselineDeferred,
                    generation = generation,
                    ownerKind = ownerKind,
                    tierWitness = tierWitness,
                )
            }
        }

    /**
     * Records [claim] as [ownerKind]'s current run target
     * when the owner is a run, capturing the claim
     * generation Stop will check. Called synchronously
     * right after the claim, before any suspension, so
     * Stop always sees the target the run is on.
     */
    private fun recordRunTarget(ownerKind: ClaimOwner, pkgName: String, claim: InstallClaim) {
        synchronized(installLock) {
            when (ownerKind) {
                is ClaimOwner.Bulk -> downloadAllTarget = RunTarget(
                    pkgName = pkgName,
                    generation = claim.generation,
                    owned = claim.owner,
                    runId = ownerKind.runId,
                )

                is ClaimOwner.Store -> storeTargets[ownerKind.storeId] = RunTarget(
                    pkgName = pkgName,
                    generation = claim.generation,
                    owned = claim.owner,
                    runId = ownerKind.runId,
                )

                ClaimOwner.Management, ClaimOwner.Manual -> Unit
            }
        }
    }

    /**
     * Notes a user Cancel from a management screen. When a
     * bulk run owns the install, its settle consults this so
     * a stopped install is never recorded or counted as a
     * failure.
     */
    fun noteInstallCancelled(pkgName: String) {
        synchronized(installLock) {
            userCancelledPkgs += pkgName
        }
    }

    private fun isUserCancelled(pkgName: String): Boolean =
        synchronized(installLock) { pkgName in userCancelledPkgs }

    /**
     * Whether the user cancelled [pkgName]'s live install
     * through any Cancel path (management row, sources-room
     * row, run Stop). The note is recorded synchronously
     * on every path — even before a download exists, where
     * the installer's own cancel has nothing to reach — so
     * an owner re-checking it after its baseline await
     * always sees a Cancel tapped in the baseline window
     * and settles Cancelled without dispatching.
     */
    fun isInstallUserCancelled(pkgName: String): Boolean = isUserCancelled(pkgName)

    /**
     * Keeps failed marks honest after a settle: a package
     * that lands after its install settled — a LEGACY prompt
     * tapped after the collector timeout, a service settle
     * racing Stop — must not keep a failed mark once it is
     * installed.
     */
    private fun ensureFailedMarkReconciliation() {
        synchronized(installLock) {
            if (failedMarkReconciliationStarted) return
            failedMarkReconciliationStarted = true
        }
        scope.launch {
            combine(
                Injekt.get<MangaExtensionManager>().installedExtensionsFlow,
                Injekt.get<AnimeExtensionManager>().installedExtensionsFlow,
            ) { manga, anime ->
                manga.map { it.pkgName }.toSet() + anime.map { it.pkgName }.toSet()
            }.collect { installed ->
                _failedPkgs.update { it - installed }
            }
        }
    }

    /**
     * The package's current version code, side-agnostic:
     * the highest of the shared (package manager) and both
     * private-loader readings, mirroring the loaders' own
     * shared/private selection — or null when the package
     * is not installed. The installed-extensions flow can
     * lag an Installed step that already emitted (or one no
     * collector saw), so settles ask directly. Baseline and
     * settle readings use this same function, so they are
     * always comparable.
     */
    private fun versionCodeNowEither(pkgName: String): Long? {
        val context = Injekt.get<Application>()
        val shared = try {
            PackageInfoCompat.getLongVersionCode(
                context.packageManager.getPackageInfo(pkgName, 0),
            )
        } catch (e: PackageManager.NameNotFoundException) {
            null
        }
        val manga = MangaExtensionLoader
            .getMangaExtensionPackageInfoFromPkgName(context, pkgName)
            ?.let { PackageInfoCompat.getLongVersionCode(it) }
        val anime = AnimeExtensionLoader
            .getAnimeExtensionPackageInfoFromPkgName(context, pkgName)
            ?.let { PackageInfoCompat.getLongVersionCode(it) }
        return listOfNotNull(shared, manga, anime).maxOrNull()
    }

    /**
     * The claim-time baseline reading: [versionCodeNowEither]
     * as a [BaselineRead]. Name-not-found reads as absent
     * (inside [versionCodeNowEither]); any other failure —
     * a package-manager restart mid-read, an archive parse
     * blowing up — completes as [BaselineRead.Failed]. A
     * read that hangs instead of throwing never completes
     * the deferred; [InstallClaim.awaitBaseline] bounds
     * every await at the shared bound and answers Failed,
     * so no owner can wedge on it. Failed is
     * never collapsed into absent: absent semantics would
     * let an update's pre-existing version prove a landing.
     */
    private fun readBaseline(pkgName: String): BaselineRead {
        return try {
            versionCodeNowEither(pkgName)
                ?.let { BaselineRead.Present(it) }
                ?: BaselineRead.Absent
        } catch (_: Exception) {
            BaselineRead.Failed
        }
    }

    /**
     * [versionCodeNowEither] for witness reads at settle
     * time: a failed reading proves nothing and reads as
     * not installed, instead of throwing out of a settle
     * (a throw inside the claim lock would leave the claim
     * deferred uncompleted).
     */
    private fun versionCodeNowEitherOrNull(pkgName: String): Long? {
        return try {
            versionCodeNowEither(pkgName)
        } catch (_: Exception) {
            null
        }
    }

    /** Whether [versionCode] proves [claim]'s install landed. */
    private fun versionProvesLanding(versionCode: Long, claim: InstallClaim): Boolean =
        claim.landedVersionProves(versionCode)

    /** Whether [versionCode] proves a landing against a settled [baseline]. */
    private fun versionProvesLanding(versionCode: Long, baseline: BaselineRead): Boolean =
        when (baseline) {
            BaselineRead.Absent -> true
            is BaselineRead.Present -> versionCode != baseline.versionCode
            BaselineRead.Failed -> false
        }

    /**
     * The landed witness for settles: true only when the
     * package is installed now at a version that proves
     * [claim]'s install landed it — absent at claim time, or
     * a changed version code. A failed update whose result
     * was lost still has its old version installed and
     * witnesses false. Error settles consult it before
     * counting a failure — an install whose result was lost
     * after the package landed counts Installed, never
     * failed. Synchronous: callers on the main thread must
     * reach it through an IO hop (the management Cancel
     * settle does), since the reading parses private
     * extension archives.
     */
    fun landedSinceClaim(pkgName: String, claim: InstallClaim): Boolean {
        if (!claim.baselineReady) return false
        val nowVersionCode = versionCodeNowEitherOrNull(pkgName) ?: return false
        return versionProvesLanding(nowVersionCode, claim)
    }

    /**
     * Waits for the installer entry owning [pkgName] to
     * settle, so a Stop/timeout settle runs its landed
     * witness after a commit still executing has landed or
     * aborted — witnessing at the cancel instant would count
     * a package that lands a moment later as not installed.
     * An activated service entry waits until it settles or
     * its watchdog deadline (activation + timeout + buffer,
     * read from the gate on its monotonic basis) passes — a
     * fixed short wait would witness before a wedged
     * entry's watchdog settle lands the package. A queued
     * service entry has no deadline yet — it is waiting
     * behind another install or for Shizuku permission,
     * which may never be answered — so its wait is capped
     * at [INSTALL_TIMEOUT_MS] from the wait's start:
     * waiting for activation without a cap would wedge the
     * claim, Stop, and the run summary forever on an
     * unanswered permission prompt. The cap only ends this
     * wait; the gate record stays registered, so a later
     * activation is still tier-gated, the claim settles
     * now, and if the package lands after that the
     * failed-mark reconciliation clears its mark. An entry
     * that activates during the wait converts to the
     * deadline-bounded wait above (its watchdog settles it
     * within the bound). LEGACY entries have no watchdog
     * and settle on the user's tap, so they keep the
     * bounded [LEGACY_WITNESS_WAIT_MS] wait. Runs
     * [NonCancellable]: Stop settles execute from a
     * cancelled collector's finally. Entries with no gate
     * registration (single explicit taps) and installs
     * still downloading have no active entry and return at
     * once.
     */
    private suspend fun awaitEntrySettleForWitness(pkgName: String) {
        withContext(NonCancellable) {
            var waitedMs = 0L
            while (InstallTierGate.hasActiveEntry(pkgName)) {
                val deadlineMs = InstallTierGate.entryWitnessDeadlineMs(pkgName)
                when {
                    deadlineMs != null -> {
                        if (InstallTierGate.monotonicNowMs() >= deadlineMs) break
                    }

                    InstallTierGate.hasWatchdogEntry(pkgName) -> {
                        // Queued service entry: cap the wait so
                        // an activation that never comes (an
                        // unanswered Shizuku permission) cannot
                        // wedge this settle forever.
                        if (waitedMs >= INSTALL_TIMEOUT_MS) break
                    }

                    else -> {
                        if (waitedMs >= LEGACY_WITNESS_WAIT_MS) break
                    }
                }
                delay(STOP_WITNESS_POLL_MS)
                waitedMs += STOP_WITNESS_POLL_MS
            }
        }
    }

    /**
     * Polls the version-aware landed witness for up to
     * [MANAGEMENT_WITNESS_WAIT_MS]: a collector timeout and
     * the installer watchdog share the same bound, so a
     * package landing at its watchdog settle can land a
     * moment after the collector gives up — witnessing
     * only at the timeout instant would settle it Failed.
     * Runs [NonCancellable] like the other settle waits: a
     * screen disposed at the timeout instant must not cut
     * the witness short.
     */
    suspend fun awaitLandedSinceClaim(pkgName: String, claim: InstallClaim): Boolean {
        return withContext(NonCancellable) {
            // The baseline predates dispatch, so it is
            // long read by witness time; awaiting it here
            // only orders a pathological early witness. The
            // await is bounded (a hung read answers Failed
            // at the shared bound, including inside this
            // NonCancellable wait), and a failed read proves
            // nothing: no landing can be witnessed against
            // it, so the settle proceeds as not landed.
            if (claim.awaitBaseline() is BaselineRead.Failed) return@withContext false
            var waitedMs = 0L
            while (waitedMs < MANAGEMENT_WITNESS_WAIT_MS) {
                if (landedSinceClaim(pkgName, claim)) return@withContext true
                delay(STOP_WITNESS_POLL_MS)
                waitedMs += STOP_WITNESS_POLL_MS
            }
            landedSinceClaim(pkgName, claim)
        }
    }

    /**
     * The settled outcome of [pkgName]'s claim, waiting for
     * the entry to settle and the claim owner to record it:
     * a stopped run carries this into its summary so a
     * package that landed during the stop counts installed
     * there exactly as its row shows. True only when the
     * recorded settle outcome is installed.
     */
    private suspend fun awaitSettledInstalled(pkgName: String): Boolean {
        // The claim already settled: its owner ran the
        // entry wait and the witness before recording the
        // outcome, so waiting for the entry again would
        // only re-run a bounded wait (a still-queued entry
        // would hold Stop for another full cap) to re-read
        // the same outcome. But not every settle ran that
        // wait: a management Cancel settles synchronously
        // at the cancel instant while its installer entry
        // may still land a moment later, so a settled
        // "not installed" is trusted only after polling
        // the landed witness against the settled baseline
        // for up to [SETTLED_OUTCOME_WAIT_MS] — a package
        // landing inside that window counts installed
        // here, exactly as its row will show. A landing
        // after the window still shows on its row and
        // clears any failed mark through reconciliation;
        // the summary keeps its at-emit truth (see
        // DownloadSummary).
        synchronized(installLock) { settledOutcomes[pkgName] }?.let { settled ->
            if (settled) return true
            return withContext(NonCancellable) {
                // No stored baseline means the claim settled
                // while its read was still pending (Stop
                // during the read): the poll is skipped and
                // row reconciliation carries any later
                // landing — polling against a pending read
                // would let a pre-existing version prove a
                // landing that never happened.
                val baseline = synchronized(installLock) { settledBaselines[pkgName] }
                    ?: return@withContext false
                // A failed read proves nothing: polling
                // against it could only waste the wait.
                if (baseline is BaselineRead.Failed) return@withContext false
                var waitedMs = 0L
                while (waitedMs < SETTLED_OUTCOME_WAIT_MS) {
                    val nowVersionCode = versionCodeNowEitherOrNull(pkgName)
                    if (nowVersionCode != null &&
                        versionProvesLanding(nowVersionCode, baseline)
                    ) {
                        synchronized(installLock) { settledOutcomes[pkgName] = true }
                        return@withContext true
                    }
                    delay(STOP_WITNESS_POLL_MS)
                    waitedMs += STOP_WITNESS_POLL_MS
                }
                false
            }
        }
        awaitEntrySettleForWitness(pkgName)
        return withContext(NonCancellable) {
            var waitedMs = 0L
            while (waitedMs < SETTLED_OUTCOME_WAIT_MS) {
                val settled = synchronized(installLock) { settledOutcomes[pkgName] }
                if (settled != null) return@withContext settled
                delay(STOP_WITNESS_POLL_MS)
                waitedMs += STOP_WITNESS_POLL_MS
            }
            synchronized(installLock) { settledOutcomes[pkgName] } == true
        }
    }

    /**
     * Claims [pkgName] for an install started outside this manager
     * (the extension management screens). Synchronous, like every
     * claim here: call it before any suspension. A non-owner must
     * await the claim's deferred instead of installing in parallel.
     */
    fun claimManagementInstall(pkgName: String): InstallClaim =
        claimInstall(pkgName, ClaimOwner.Management)

    /**
     * Settles a claim taken via [claimManagementInstall] with the
     * install's real outcome. [recordFailure] is false when the
     * install was cancelled — a stopped install is not a failed
     * package.
     */
    fun releaseManagementInstall(
        pkgName: String,
        claim: InstallClaim,
        success: Boolean,
        recordFailure: Boolean = true,
    ) {
        releaseInstall(pkgName, claim, success, recordFailure)
    }

    /**
     * The settled truth one [releaseInstall] call
     * accounts from: [effectiveSuccess] is the outcome
     * the release recorded (its landed witness included)
     * and [tierBlockedRecorded] whether the tier witness
     * was actually recorded for awaiters. The owner
     * counts from this value — never from its pre-release
     * vars — so owner and awaiter read the same settle:
     * a package landing between the owner's witness read
     * and the release's re-read counts Installed on both
     * sides, and a gate firing after the release records
     * no witness and counts on neither.
     */
    private data class ReleaseOutcome(
        val effectiveSuccess: Boolean,
        val tierBlockedRecorded: Boolean,
    )

    /**
     * Settles a claim: releases the package and wakes every
     * awaiter with the real outcome. [recordFailure] is false
     * when the run was cancelled or never reached the install —
     * a stopped run is not a failed package. [tierBlocked]
     * records the tier attribution beside the settle (see
     * [settledTierBlocked]) so awaiters count the same
     * SkippedByTier the owner counts. Returns the settled
     * truth ([ReleaseOutcome]): the releasing call's own
     * recorded outcome, or — when another path already
     * settled this claim — the outcome that settle
     * recorded, read back from the claim itself.
     */
    private fun releaseInstall(
        pkgName: String,
        claim: InstallClaim,
        success: Boolean,
        recordFailure: Boolean = true,
        tierBlocked: Boolean = false,
    ): ReleaseOutcome {
        return synchronized(installLock) {
            // Settling is idempotent and first-release-wins: a claim
            // released from the cancel path must not be re-settled
            // (or have its outcome rewritten) when the owner's
            // collect later finishes, and a stale release must
            // never clear the flags of a newer claim for the same
            // package. Only the claim still registered for the
            // package may settle it. A stale release still
            // answers with the truth the winning settle
            // recorded — the claim deferred's completed value
            // and its tier witness — so its owner accounts
            // exactly as the awaiters of that settle do.
            if (inFlightInstalls[pkgName] !== claim.deferred) {
                val settledSuccess = if (claim.deferred.isCompleted) {
                    claim.deferred.getCompleted()
                } else {
                    settledOutcomes[pkgName] ?: false
                }
                return@synchronized ReleaseOutcome(
                    effectiveSuccess = settledSuccess,
                    tierBlockedRecorded = !settledSuccess &&
                        (
                            claim.tierWitness.get() ||
                                settledTierBlocked[pkgName] == claim.generation
                            ),
                )
            }
            inFlightInstalls.remove(pkgName)
            claimBaselines.remove(pkgName)
            claimGenerations.remove(pkgName)
            claimOwners.remove(pkgName)
            claimTierWitnesses.remove(pkgName)
            // Keep the baseline beside the settled outcome:
            // a stopped run polls the landed witness against
            // it after this settle (see awaitSettledInstalled).
            // Only a completed read is stored: a baseline
            // still pending means the owner never dispatched
            // (it awaits the baseline first), so no landing
            // can be owed to this claim — and storing the
            // pending read as absent would let a
            // pre-existing version prove one.
            claim.baselineIfReady()?.let { settledBaselines[pkgName] = it }
                ?: settledBaselines.remove(pkgName)
            _installingPkgs.update { it - pkgName }
            // Landed witness on every settle: an Error (or
            // any non-success) settle whose package actually
            // landed — result lost after the commit, private
            // install landed despite its error report —
            // counts Installed, never failed. The claim
            // baseline keeps updates honest: presence alone
            // never proves an update landed.
            val effectiveSuccess = success || landedSinceClaim(pkgName, claim)
            settledOutcomes[pkgName] = effectiveSuccess
            // Tier witness for awaiters, written inside the
            // lock before the deferred completes below, so
            // every woken awaiter sees it — in the
            // per-package entry and in the claim's shared
            // holder, which outlives the entry's pruning.
            // Only a settle the gate actually kept from
            // landing records it: a package that landed
            // anyway counts Installed everywhere (Installed
            // outranks SkippedByTier). Any other settle
            // clears the entry, so no stale generation
            // survives beside this settle's outcome.
            val tierBlockedRecorded = tierBlocked && !effectiveSuccess
            if (tierBlockedRecorded) {
                settledTierBlocked[pkgName] = claim.generation
                claim.tierWitness.set(true)
            } else {
                settledTierBlocked.remove(pkgName)
            }
            // A noted user cancel suppresses the failure
            // mark whoever settles the claim: the cancel may
            // come from another owner than the settler (a
            // store Stop cancelling a download-all install, a
            // sources-room row Cancel cancelling a
            // management install), and the settler's own
            // recordFailure cannot know about it.
            val effectiveRecordFailure = recordFailure && pkgName !in userCancelledPkgs
            // Settled packages leave the plan at once, so a failed
            // target reads as failed during the run, never Queued.
            _plannedPkgs.update { it - pkgName }
            _failedPkgs.update { current ->
                when {
                    effectiveSuccess -> current - pkgName
                    effectiveRecordFailure -> current + pkgName
                    else -> current
                }
            }
            // Complete inside the lock: removal and completion are
            // one atomic step, so no claim can land in between and
            // start a duplicate install. Completing a deferred
            // never blocks — it only schedules awaiters' resumption
            // (and the monitor is reentrant if one resumes inline).
            claim.deferred.complete(effectiveSuccess)
            ReleaseOutcome(
                effectiveSuccess = effectiveSuccess,
                tierBlockedRecorded = tierBlockedRecorded,
            )
        }
    }

    /**
     * Whether [claim]'s settle was kept from landing by
     * the tier gate (see [settledTierBlocked]). Awaiters
     * consult it after the claim deferred completes
     * not-installed, so their summary counts the same
     * SkippedByTier the owner counted. The claim's own
     * shared witness answers first — it survives the
     * per-package entry's pruning at a fresher claim —
     * with the generation-tagged entry as its mirror. A
     * torn claim (generation -1, an unset holder) matches
     * nothing and proves nothing.
     */
    private fun claimSettledTierBlocked(pkgName: String, claim: InstallClaim): Boolean =
        claim.tierWitness.get() ||
            synchronized(installLock) { settledTierBlocked[pkgName] == claim.generation }

    // Raw extension lists fetched for stores that are not enabled yet,
    // so the exact download-all total can be shown before the tap.
    // Failures are remembered too, so a flaky connection is not
    // retried on every state refresh.
    // Concurrent maps: prefetch reads, count refreshes, and
    // run resets touch these from different coroutines, and
    // a plain HashMap can corrupt or lose entries under that
    // access.
    private val prefetchedManga = ConcurrentHashMap<String, List<MangaExtension.Available>>()
    private val prefetchedAnime = ConcurrentHashMap<String, List<AnimeExtension.Available>>()
    private val prefetchFailed = ConcurrentHashMap.newKeySet<String>()

    /** Lets the next count retry stores whose index fetch failed. */
    fun clearPrefetchFailures() {
        prefetchFailed.clear()
    }

    fun noteFetched(side: CommunityStore.Side) {
        _fetchedSides.update { it + side }
    }

    fun clearFetchedSides() {
        _fetchedSides.value = emptySet()
    }

    val recommendedEntries: List<CommunityStore>
        get() = CommunityStoreCatalog.entries.filter {
            !it.selfHosted && it.id != MIRROR_STORE_ID
        }

    fun dismissSummary() {
        _summary.value = null
    }

    /**
     * Whether the selected installer needs the
     * install-unknown-apps grant and does not have it.
     * Bulk runs check this before starting: with LEGACY or
     * PackageInstaller selected, starting without the grant
     * fires a system prompt per extension (or fails the
     * run entry by entry on MIUI/API 26-30) instead of one
     * grant flow up front. PRIVATE (the default) and
     * Shizuku never need it.
     */
    fun installPermissionMissing(): Boolean {
        val installer = Injekt.get<BasePreferences>().extensionInstaller().get()
        if (!installer.requiresSystemPermission) return false
        return !Injekt.get<Application>().packageManager.canRequestPackageInstalls()
    }

    /**
     * Whether LEGACY is the effective installer (the preference
     * check maps a stored PACKAGEINSTALLER to LEGACY on MIUI, so
     * this reads the mode installs will actually use). LEGACY
     * surfaces its install prompt through a notification when the
     * app is backgrounded, so a bulk-run start asks for the
     * notification permission contextually first (see
     * SourcesScreen); the run proceeds either way, since the
     * foreground prompt path needs no notification.
     */
    fun legacyInstallerSelected(): Boolean {
        return Injekt.get<BasePreferences>().extensionInstaller().get() ==
            BasePreferences.ExtensionInstaller.LEGACY
    }

    /**
     * Holds the process in the foreground for a bulk run
     * (see [DownloadAllService]). Refcounted across the
     * download-all and store runs. A start the system
     * refuses (a resume from a background-started
     * process) is logged, never fatal: the run proceeds
     * unguarded and its persisted record covers a death.
     */
    private fun acquireRunForeground() {
        if (foregroundRefs.incrementAndGet() != 1) return
        val context = Injekt.get<Application>()
        try {
            ContextCompat.startForegroundService(
                context,
                Intent(context, DownloadAllService::class.java),
            )
        } catch (e: Exception) {
            logcat(LogPriority.ERROR, e) { "Failed to start download-all foreground service" }
        }
    }

    private fun releaseRunForeground() {
        if (foregroundRefs.decrementAndGet() > 0) return
        foregroundRefs.set(0)
        val context = Injekt.get<Application>()
        try {
            context.stopService(Intent(context, DownloadAllService::class.java))
        } catch (e: Exception) {
            logcat(LogPriority.ERROR, e) { "Failed to stop download-all foreground service" }
        }
    }

    private fun runRecordPrefs() =
        Injekt.get<Application>().getSharedPreferences(RUN_RECORD_PREFS, Context.MODE_PRIVATE)

    /**
     * Persists [record] synchronously: the record must be
     * on disk before the run moves on, or a process death
     * could still lose the target it just settled.
     */
    private fun persistRunRecord(record: DownloadAllRunRecord) {
        runRecordPrefs().edit()
            .putLong(KEY_RUN_TOKEN, record.runToken)
            .putLong(KEY_RUN_STARTED_AT, record.startedAtMs)
            .putString(KEY_RUN_ENABLED_IDS, record.enabledIds.joinToString(","))
            .putBoolean(KEY_RUN_PLAN_READY, record.planReady)
            .putString(KEY_RUN_REMAINING_MANGA, record.remainingManga.joinToString(","))
            .putString(KEY_RUN_REMAINING_ANIME, record.remainingAnime.joinToString(","))
            .putString(
                KEY_RUN_DOWNLOAD_IDS,
                record.downloadIds.entries.joinToString(";") { "${it.key}|${it.value}" },
            )
            .putInt(KEY_RUN_INSTALLED, record.installed)
            .putInt(KEY_RUN_FAILED, record.failed)
            .putInt(KEY_RUN_SKIPPED, record.skippedByContentSetting)
            .putInt(KEY_RUN_RESUME_ATTEMPTS, record.resumeAttempts)
            .putString(KEY_RUN_ENABLING_FAILED, record.enablingFailedIds.joinToString(","))
            .commit()
    }

    private fun loadRunRecord(): DownloadAllRunRecord? {
        val prefs = runRecordPrefs()
        if (!prefs.contains(KEY_RUN_STARTED_AT)) return null
        fun stringList(key: String): List<String> =
            prefs.getString(key, null)
                ?.split(",")
                ?.filter { it.isNotBlank() }
                ?: emptyList()
        val downloadIds = prefs.getString(KEY_RUN_DOWNLOAD_IDS, null)
            ?.split(";")
            ?.mapNotNull { entry ->
                val parts = entry.split("|")
                val id = parts.getOrNull(1)?.toLongOrNull()
                if (parts.size == 2 && id != null) parts[0] to id else null
            }
            ?.toMap()
            ?: emptyMap()
        return DownloadAllRunRecord(
            runToken = prefs.getLong(KEY_RUN_TOKEN, 0L),
            startedAtMs = prefs.getLong(KEY_RUN_STARTED_AT, 0L),
            enabledIds = stringList(KEY_RUN_ENABLED_IDS).toSet(),
            planReady = prefs.getBoolean(KEY_RUN_PLAN_READY, false),
            remainingManga = stringList(KEY_RUN_REMAINING_MANGA),
            remainingAnime = stringList(KEY_RUN_REMAINING_ANIME),
            downloadIds = downloadIds,
            installed = prefs.getInt(KEY_RUN_INSTALLED, 0),
            failed = prefs.getInt(KEY_RUN_FAILED, 0),
            skippedByContentSetting = prefs.getInt(KEY_RUN_SKIPPED, 0),
            resumeAttempts = prefs.getInt(KEY_RUN_RESUME_ATTEMPTS, 0),
            enablingFailedIds = stringList(KEY_RUN_ENABLING_FAILED).toSet(),
        )
    }

    private fun clearPersistedRunRecord() {
        runRecordPrefs().edit().clear().commit()
    }

    /**
     * Applies [transform] to the live run's record and
     * persists the result before returning. No-ops when
     * no download-all run is live (store and manual
     * installs share the install runners but own no
     * record).
     */
    private fun updateRunRecord(transform: (DownloadAllRunRecord) -> DownloadAllRunRecord) {
        synchronized(recordLock) {
            val current = activeRunRecord ?: return
            val next = transform(current)
            activeRunRecord = next
            persistRunRecord(next)
        }
    }

    /** Store ids enabled right now, for a resumed run's enabling plan. */
    private suspend fun currentEnabledIds(): Set<String> {
        val animeStores = Injekt.get<GetAnimeExtensionStores>().subscribe().first()
        val mangaStores = Injekt.get<GetMangaExtensionStores>().subscribe().first()
        return CommunityStoreMatcher.enabledIds(
            CommunityStoreCatalog.entries,
            animeStores,
            mangaStores,
        )
    }

    /**
     * Resumes a download-all run a dead process left
     * behind. Called on app start: a record still on disk
     * means the run neither finished nor was stopped (both
     * clear it), so the user's tap is still owed its
     * completion. Resuming re-runs the run from its
     * persisted remainder — targets that landed while the
     * process was dead count installed, targets whose
     * system download survived reattach to it, the rest
     * download fresh. A record that is stale, or that has
     * already resumed [MAX_RUN_RESUME_ATTEMPTS] times, is
     * dropped instead of looping.
     */
    fun resumeInterruptedRun() {
        // Main process only: App.onCreate also runs in
        // the :error_handler process, and a resume from
        // both processes at once would run the same run
        // twice and double-install.
        if (!Injekt.get<Application>().isMainProcess()) return
        if (_progress.value != null) return
        val record = loadRunRecord() ?: return
        val ageMs = System.currentTimeMillis() - record.startedAtMs
        if (ageMs > RUN_RECORD_MAX_AGE_MS || record.resumeAttempts >= MAX_RUN_RESUME_ATTEMPTS) {
            logcat(LogPriority.ERROR) {
                "Dropping stale download-all run record (ageMs=$ageMs, attempts=${record.resumeAttempts})"
            }
            clearPersistedRunRecord()
            return
        }
        startInternal(
            record.enabledIds,
            record.copy(resumeAttempts = record.resumeAttempts + 1),
        )
    }

    fun start(enabledIds: Set<String>) {
        startInternal(enabledIds, resume = null)
    }

    /**
     * One download-all run, fresh or resumed. The run is
     * persisted from its first moment ([DownloadAllRunRecord])
     * and guarded by the foreground service, so neither
     * screen-off background limits nor a process death can
     * silently abort it: death leaves the record behind
     * and [resumeInterruptedRun] continues from it. A
     * finished or user-stopped run clears its record in
     * the finally below — only death leaves one.
     */
    private fun startInternal(enabledIds: Set<String>, resume: DownloadAllRunRecord?) {
        if (_progress.value != null) return
        // This run's identity: its claims carry it, and its
        // Stop cancels only claims tagged with it.
        val runId = synchronized(installLock) {
            val id = ++nextRunId
            downloadAllRunId = id
            id
        }
        // Install-permission pre-flight, before any
        // enabling or downloading: without the grant, a
        // system-installer run prompts (or fails) per
        // extension instead of asking once up front. The
        // sources room gates the tap with the grant flow;
        // this belt keeps every other caller honest. A
        // resumed run keeps its record (attempt already
        // counted) so a later relaunch after the grant
        // still resumes it.
        if (resume == null && installPermissionMissing()) {
            _summary.value = DownloadSummary(
                installed = 0,
                failed = 0,
                runError = true,
            )
            return
        }
        val record = (
            resume ?: DownloadAllRunRecord(
                runToken = runId,
                startedAtMs = System.currentTimeMillis(),
                enabledIds = enabledIds,
            )
            ).copy(runToken = runId)
        synchronized(recordLock) {
            activeRunRecord = record
            persistRunRecord(record)
        }
        if (installPermissionMissing()) {
            synchronized(recordLock) {
                if (activeRunRecord?.runToken == runId) activeRunRecord = null
            }
            _summary.value = DownloadSummary(
                installed = record.installed,
                failed = record.failed + record.enablingFailedIds.size,
                runError = true,
                skippedByContentSetting = record.skippedByContentSetting,
            )
            return
        }
        _summary.value = null
        _progress.value = DownloadAllProgress(
            phase = DownloadAllProgress.Phase.ENABLING,
            total = 0,
            done = 0,
            currentName = null,
        )
        acquireRunForeground()
        downloadJob = scope.launch {
            var installed = record.installed
            var failed = record.failed
            var skippedByContentSetting = record.skippedByContentSetting
            val enablingFailed = record.enablingFailedIds.toMutableSet()
            // A resumed run whose installs already began
            // before the death keeps its run-error
            // semantics: a fetch failure now is not a
            // pre-install failure.
            var installAttempted = record.planReady &&
                (
                    record.installed +
                        record.failed +
                        record.skippedByContentSetting > 0 ||
                        record.downloadIds.isNotEmpty()
                    )
            // The package whose install is in flight right
            // now, so a Stop landing mid-commit can carry its
            // witness outcome into the stopped summary.
            var inFlightPkg: String? = null
            try {
                val mangaManager = Injekt.get<MangaExtensionManager>()
                val animeManager = Injekt.get<AnimeExtensionManager>()

                // A resumed run re-plans enabling against
                // the stores enabled right now: stores the
                // dead attempt already enabled are not
                // re-added, and a store whose enabling
                // failed then is retried — counted once
                // across the whole run, and un-counted if
                // the retry succeeds.
                val effectiveEnabledIds = if (resume != null) {
                    currentEnabledIds()
                } else {
                    enabledIds
                }
                val plan = CommunityStoreMatcher.planEnableAll(
                    recommendedEntries,
                    effectiveEnabledIds,
                )
                plan.forEachIndexed { index, entry ->
                    ensureActive()
                    _progress.value = DownloadAllProgress(
                        phase = DownloadAllProgress.Phase.ENABLING,
                        total = plan.size,
                        done = index,
                        currentName = entry.name,
                    )
                    if (enable(entry) != null) {
                        enablingFailed += entry.id
                    } else {
                        enablingFailed -= entry.id
                    }
                    updateRunRecord {
                        it.copy(enablingFailedIds = enablingFailed.toSet())
                    }
                }

                fetchSide(CommunityStore.Side.MANGA)
                fetchSide(CommunityStore.Side.ANIME)
                prefetchedManga.clear()
                prefetchedAnime.clear()
                prefetchFailed.clear()

                // Fresh run: curate the plan. Resumed run:
                // the persisted remainder is the plan —
                // targets that landed while the process was
                // dead count installed, targets the store
                // no longer offers count failed, and the
                // rest install in their original order.
                // Re-curating instead would silently swap
                // the user's interrupted plan for a new one.
                val mangaTargets: List<MangaExtension.Available>
                val animeTargets: List<AnimeExtension.Available>
                if (record.planReady) {
                    val mangaInstalledPkgs = mangaManager.installedExtensionsFlow.first()
                        .map { it.pkgName }
                        .toSet()
                    val mangaByPkg = mangaManager.availableExtensionsFlow.first()
                        .associateBy { it.pkgName }
                    mangaTargets = record.remainingManga.mapNotNull { pkgName ->
                        when {
                            pkgName in mangaInstalledPkgs -> {
                                installed++
                                null
                            }

                            mangaByPkg[pkgName] != null -> mangaByPkg.getValue(pkgName)

                            else -> {
                                failed++
                                null
                            }
                        }
                    }
                    val animeInstalledPkgs = animeManager.installedExtensionsFlow.first()
                        .map { it.pkgName }
                        .toSet()
                    val animeByPkg = animeManager.availableExtensionsFlow.first()
                        .associateBy { it.pkgName }
                    animeTargets = record.remainingAnime.mapNotNull { pkgName ->
                        when {
                            pkgName in animeInstalledPkgs -> {
                                installed++
                                null
                            }

                            animeByPkg[pkgName] != null -> animeByPkg.getValue(pkgName)

                            else -> {
                                failed++
                                null
                            }
                        }
                    }
                } else {
                    mangaTargets = curatedMangaTargets(
                        available = mangaManager.availableExtensionsFlow.first(),
                        installedPkgs = mangaManager.installedExtensionsFlow.first()
                            .map { it.pkgName }
                            .toSet(),
                    )
                    animeTargets = curatedAnimeTargets(
                        available = animeManager.availableExtensionsFlow.first(),
                        installedPkgs = animeManager.installedExtensionsFlow.first()
                            .map { it.pkgName }
                            .toSet(),
                    )
                }
                updateRunRecord {
                    it.copy(
                        planReady = true,
                        remainingManga = mangaTargets.map { target -> target.pkgName },
                        remainingAnime = animeTargets.map { target -> target.pkgName },
                        installed = installed,
                        failed = failed,
                        skippedByContentSetting = skippedByContentSetting,
                    )
                }
                val total = mangaTargets.size + animeTargets.size
                _plannedPkgs.value = mangaTargets.map { it.pkgName }.toSet() +
                    animeTargets.map { it.pkgName }.toSet()
                // A fresh attempt clears the previous run's failure
                // marks for its targets, so Queued never sits over
                // a stale failure.
                _failedPkgs.update { it - _plannedPkgs.value }
                var done = 0

                fun report(name: String?) {
                    _progress.value = DownloadAllProgress(
                        phase = DownloadAllProgress.Phase.INSTALLING,
                        total = total,
                        done = done,
                        currentName = name,
                    )
                }
                report(null)

                mangaTargets.forEach { extension ->
                    ensureActive()
                    report(extension.name)
                    // The tier is re-read before every install, not
                    // only when the plan was built: lowering the
                    // content setting mid-run must stop the NSFW
                    // targets still waiting, and they count as
                    // skipped by the setting — never installed and
                    // never failed.
                    if (!mangaPermittedAtCurrentTier(extension)) {
                        skippedByContentSetting++
                        _plannedPkgs.update { it - extension.pkgName }
                    } else {
                        // The tier is re-checked again at the
                        // package-install step itself, so a target
                        // whose download was already in flight when
                        // the setting dropped still counts as
                        // skipped here, never installed or failed.
                        installAttempted = true
                        inFlightPkg = extension.pkgName
                        // installManga records this run's
                        // target (package + claim generation)
                        // synchronously at its claim.
                        when (installManga(extension, ClaimOwner.Bulk(runId))) {
                            InstallOutcome.Installed -> installed++

                            InstallOutcome.SkippedByTier -> skippedByContentSetting++

                            InstallOutcome.Failed -> failed++

                            // Stopped by the user: counted
                            // neither installed nor failed.
                            InstallOutcome.Cancelled -> Unit
                        }
                        inFlightPkg = null
                        clearDownloadAllTarget(extension.pkgName, runId)
                    }
                    // The settle is durable before the run
                    // moves on: a death after this line
                    // resumes past this target, never
                    // re-installs or re-counts it.
                    updateRunRecord {
                        it.copy(
                            remainingManga = it.remainingManga - extension.pkgName,
                            downloadIds = it.downloadIds - "m:${extension.pkgName}",
                            installed = installed,
                            failed = failed,
                            skippedByContentSetting = skippedByContentSetting,
                        )
                    }
                    done++
                    report(extension.name)
                }
                animeTargets.forEach { extension ->
                    ensureActive()
                    report(extension.name)
                    if (!animePermittedAtCurrentTier(extension)) {
                        skippedByContentSetting++
                        _plannedPkgs.update { it - extension.pkgName }
                    } else {
                        installAttempted = true
                        inFlightPkg = extension.pkgName
                        when (installAnime(extension, ClaimOwner.Bulk(runId))) {
                            InstallOutcome.Installed -> installed++
                            InstallOutcome.SkippedByTier -> skippedByContentSetting++
                            InstallOutcome.Failed -> failed++
                            InstallOutcome.Cancelled -> Unit
                        }
                        inFlightPkg = null
                        clearDownloadAllTarget(extension.pkgName, runId)
                    }
                    updateRunRecord {
                        it.copy(
                            remainingAnime = it.remainingAnime - extension.pkgName,
                            downloadIds = it.downloadIds - "a:${extension.pkgName}",
                            installed = installed,
                            failed = failed,
                            skippedByContentSetting = skippedByContentSetting,
                        )
                    }
                    done++
                    report(extension.name)
                }

                // At-emit truth (see DownloadSummary): rows
                // reconcile live afterwards, this count
                // does not.
                _summary.value = DownloadSummary(
                    installed = installed,
                    failed = failed + enablingFailed.size,
                    skippedByContentSetting = skippedByContentSetting,
                )
            } catch (e: CancellationException) {
                // Stop during a commit still executing: the
                // in-flight install's witness outcome is
                // carried into the stopped summary before the
                // cancellation rethrows, so a package that
                // landed counts installed here exactly as its
                // row shows — never undercounted. Only a
                // target this run owns carries its witness:
                // a foreign claim the run merely awaited was
                // not cancelled by Stop and keeps installing
                // under its owner, so this run counts it
                // neither installed nor failed (cancelled
                // for this run) and its row reconciles
                // through the installed flow.
                inFlightPkg?.let { pkgName ->
                    val target = synchronized(installLock) { downloadAllTarget }
                    val owned = target?.pkgName == pkgName &&
                        target.runId == runId &&
                        target.owned
                    if (owned && awaitSettledInstalled(pkgName)) installed++
                }
                _summary.value = DownloadSummary(
                    installed = installed,
                    failed = failed + enablingFailed.size,
                    stopped = true,
                    skippedByContentSetting = skippedByContentSetting,
                )
                throw e
            } catch (_: Exception) {
                // The run always finishes with an honest summary; a
                // wedged progress bar is never an outcome. The
                // extra failure counts only an install that was
                // actually attempted and interrupted: a failure
                // before any install (store enabling, fetching)
                // is a run error, not a failed package.
                _summary.value = DownloadSummary(
                    installed = installed,
                    failed = (if (installAttempted) failed + 1 else failed) +
                        enablingFailed.size,
                    runError = !installAttempted,
                    skippedByContentSetting = skippedByContentSetting,
                )
            } finally {
                // The run settled (finished, stopped, or
                // errored): its record dies with it, so
                // only a process death — which never runs
                // this finally — leaves a record to resume.
                synchronized(recordLock) {
                    if (activeRunRecord?.runToken == runId) {
                        activeRunRecord = null
                        clearPersistedRunRecord()
                    }
                }
                releaseRunForeground()
                _progress.value = null
                // Installing flags are released per package by
                // their claim owners, never cleared wholesale: a
                // single-store run overlapping this one keeps its
                // rows disabled until its installs settle.
                _plannedPkgs.value = emptySet()
                synchronized(installLock) {
                    // Only this run's target and identity
                    // clear: a stale finally must never wipe
                    // a newer run's registration.
                    if (downloadAllTarget?.runId == runId) downloadAllTarget = null
                    if (downloadAllRunId == runId) downloadAllRunId = null
                }
                downloadJob = null
            }
        }
    }

    /**
     * Clears the download-all target only when it is still
     * this run's target for [pkgName]: the clear half of
     * the settle-to-clear window — a target recorded by a
     * newer run (different run id) is never wiped by a
     * stale clear.
     */
    private fun clearDownloadAllTarget(pkgName: String, runId: Long) {
        synchronized(installLock) {
            val target = downloadAllTarget
            if (target?.pkgName == pkgName && target.runId == runId) {
                downloadAllTarget = null
            }
        }
    }

    /** Store twin of [clearDownloadAllTarget]. */
    private fun clearStoreTarget(storeId: String, pkgName: String, runId: Long) {
        synchronized(installLock) {
            val target = storeTargets[storeId]
            if (target?.pkgName == pkgName && target.runId == runId) {
                storeTargets.remove(storeId)
            }
        }
    }

    /**
     * Cancels [pkgName]'s install only when its live claim
     * is still the exact claim a run Stop targeted: same
     * [generation] and same [expectedOwner]. The check and
     * the cancel note are one step under the lock, so the
     * note can never land on a fresh claim that started
     * after the targeted claim settled (the
     * settle-to-clear window); the installer cancel then
     * issues outside the lock. A non-owned target (the run
     * merely awaited a foreign claim) never reaches here:
     * Stop settles the run's own accounting and the
     * foreign install continues under its owner.
     */
    private fun cancelOwnedInstall(
        pkgName: String,
        generation: Long,
        expectedOwner: ClaimOwner,
    ) {
        val noted = synchronized(installLock) {
            if (claimGenerations[pkgName] == generation &&
                claimOwners[pkgName] == expectedOwner
            ) {
                userCancelledPkgs += pkgName
                true
            } else {
                false
            }
        }
        if (noted) issueInstallerCancel(pkgName)
    }

    /** Stops the running download-all; what is already installed stays. */
    fun cancelDownloadAll() {
        val job = downloadJob ?: return
        // Stop must reach the in-flight installs this run
        // owns, not only the collector: cancelling the job
        // alone would leave an owned installer entry
        // running detached, free to land after the user
        // stopped the run. The entry settles itself
        // (abandoned session, flagged Shizuku entry); its
        // tier gate stays registered until then. Only this
        // run's claims are cancelled: a store run's or a
        // manual install in flight at the same time is a
        // separate explicit action and keeps running — a
        // target this run merely awaited counts cancelled
        // for this run, and its package may still land
        // under its owner.
        val (runId, owned) = synchronized(installLock) {
            val runId = downloadAllRunId
            val result = mutableListOf<Pair<String, Long>>()
            if (runId != null) {
                val expected = ClaimOwner.Bulk(runId)
                (activeMangaInstalls.keys + activeAnimeInstalls.keys).forEach { pkgName ->
                    if (claimOwners[pkgName] == expected) {
                        claimGenerations[pkgName]?.let { result += pkgName to it }
                    }
                }
                // The run's current target, when the run
                // dispatched it (it owns the claim): cancel
                // it even before its active-map entry lands.
                // A foreign-owned target is left running.
                val target = downloadAllTarget
                if (target != null &&
                    target.runId == runId &&
                    target.owned &&
                    result.none { it.first == target.pkgName }
                ) {
                    result += target.pkgName to target.generation
                }
            }
            runId to result
        }
        if (runId != null) {
            owned.forEach { (pkgName, generation) ->
                cancelOwnedInstall(pkgName, generation, ClaimOwner.Bulk(runId))
            }
        }
        job.cancel()
    }

    /**
     * Install one store: enable it, then install its curated
     * extensions (same cap as download-all; the rest stay pickable
     * from the store's list). Runs in the app scope, so it survives
     * leaving the room.
     */
    fun installStore(entry: CommunityStore, enabledIds: Set<String>) {
        if (entry.id in _installingStoreIds.value || _progress.value != null) return
        // Same pre-flight as download-all: a store run
        // without the install grant would prompt (or fail)
        // per extension instead of asking once up front.
        // The sources room gates the tap with the grant
        // flow; this belt records the failure honestly.
        if (installPermissionMissing()) {
            _failures.update { it + (entry.id to EnableFailure.InstallFailed) }
            return
        }
        _installingStoreIds.update { it + entry.id }
        // This run's identity: its claims carry it, and its
        // Stop cancels only claims tagged with it.
        val runId = synchronized(installLock) { ++nextRunId }
        // Lazy start: the job is registered before it can
        // run, so its finally can never remove a registration
        // that has not landed yet (or leave a completed job
        // registered for Stop to find).
        val job = scope.launch(start = CoroutineStart.LAZY) {
            var anyTargetFailed = false
            try {
                var failure: EnableFailure? = null
                if (entry.id !in enabledIds) {
                    failure = enable(entry)
                }
                if (failure == null) {
                    fetchSide(entry.side)
                    val targetsInstalled = when (entry.side) {
                        CommunityStore.Side.MANGA -> {
                            val manager = Injekt.get<MangaExtensionManager>()
                            val targets = curatedMangaTargets(
                                available = manager.availableExtensionsFlow.first(),
                                installedPkgs = manager.installedExtensionsFlow.first()
                                    .map { it.pkgName }
                                    .toSet(),
                                entry = entry,
                            )
                            var allInstalled = true
                            targets.forEach { target ->
                                ensureActive()
                                // Same mid-run tier re-check as
                                // download-all: a target the setting
                                // now blocks is skipped, not failed —
                                // including one blocked at the
                                // package-install step mid-download.
                                // installManga records this run's
                                // target (package + claim
                                // generation) at its claim; the
                                // finally clears only this run's
                                // target.
                                try {
                                    if (mangaPermittedAtCurrentTier(target) &&
                                        installManga(
                                            target,
                                            ClaimOwner.Store(entry.id, runId),
                                        ) == InstallOutcome.Failed
                                    ) {
                                        allInstalled = false
                                        anyTargetFailed = true
                                    }
                                } finally {
                                    clearStoreTarget(entry.id, target.pkgName, runId)
                                }
                            }
                            allInstalled
                        }

                        CommunityStore.Side.ANIME -> {
                            val manager = Injekt.get<AnimeExtensionManager>()
                            val targets = curatedAnimeTargets(
                                available = manager.availableExtensionsFlow.first(),
                                installedPkgs = manager.installedExtensionsFlow.first()
                                    .map { it.pkgName }
                                    .toSet(),
                                entry = entry,
                            )
                            var allInstalled = true
                            targets.forEach { target ->
                                ensureActive()
                                try {
                                    if (animePermittedAtCurrentTier(target) &&
                                        installAnime(
                                            target,
                                            ClaimOwner.Store(entry.id, runId),
                                        ) == InstallOutcome.Failed
                                    ) {
                                        allInstalled = false
                                        anyTargetFailed = true
                                    }
                                } finally {
                                    clearStoreTarget(entry.id, target.pkgName, runId)
                                }
                            }
                            allInstalled
                        }
                    }
                    if (!targetsInstalled) failure = EnableFailure.InstallFailed
                }
                _failures.update { current ->
                    if (failure != null) current + (entry.id to failure) else current - entry.id
                }
            } catch (e: CancellationException) {
                // Stopped store run: a target that genuinely
                // failed before the stop keeps its failure
                // mark; the stopped remainder counts neither
                // installed nor failed, and a package that
                // landed during the stop shows installed on
                // its row (its claim settle witnesses it).
                if (anyTargetFailed) {
                    _failures.update { it + (entry.id to EnableFailure.InstallFailed) }
                }
                throw e
            } catch (_: Exception) {
                _failures.update { it + (entry.id to EnableFailure.InstallFailed) }
            } finally {
                synchronized(installLock) {
                    storeJobs.remove(entry.id)
                    if (storeRunIds[entry.id] == runId) {
                        storeRunIds.remove(entry.id)
                        storeTargets.remove(entry.id)
                    }
                }
                _installingStoreIds.update { it - entry.id }
            }
        }
        synchronized(installLock) {
            storeJobs[entry.id] = job
            storeRunIds[entry.id] = runId
        }
        // Cleanup on completion, not only in the body's
        // finally: a LAZY job cancelled before start()
        // completes without ever running its body, so its
        // finally would never unregister it and the store
        // card would read installing forever. Completion
        // handlers fire for never-started jobs too. The
        // cleanup is idempotent and identity-checked, so
        // running it after the finally is harmless and can
        // never unregister a newer run.
        job.invokeOnCompletion {
            // The foreground guard releases with the job,
            // started or not: the acquire below pairs with
            // exactly this completion.
            releaseRunForeground()
            // Only the still-registered job cleans up: if
            // the body's finally already unregistered this
            // job (and a newer run registered in its
            // place), this late handler must not clear the
            // newer run's state.
            val wasCurrent = synchronized(installLock) {
                if (storeJobs[entry.id] === job) {
                    storeJobs.remove(entry.id)
                    if (storeRunIds[entry.id] == runId) {
                        storeRunIds.remove(entry.id)
                        storeTargets.remove(entry.id)
                    }
                    true
                } else {
                    false
                }
            }
            if (wasCurrent) {
                _installingStoreIds.update { it - entry.id }
            }
        }
        acquireRunForeground()
        job.start()
    }

    /**
     * Stops one store's running install; what is already
     * installed stays. Mirrors [cancelDownloadAll]: Stop
     * reaches the in-flight install itself, not only the
     * run's collector — cancelling the job alone would leave
     * the installer entry running detached, free to land
     * after the user stopped the run. The entry settles
     * itself (abandoned session, flagged Shizuku entry);
     * its tier gate stays registered until then.
     */
    fun cancelStoreRun(entry: CommunityStore) {
        val job = synchronized(installLock) { storeJobs[entry.id] } ?: return
        val (runId, target) = synchronized(installLock) {
            storeRunIds[entry.id] to storeTargets[entry.id]
        }
        if (runId != null && target != null && target.runId == runId && target.owned) {
            // This run dispatched the target (it owns the
            // claim): cancel that exact claim — generation
            // and owner re-checked under the lock, so a
            // claim that settled and was replaced by a
            // manual one in the settle-to-clear window is
            // never touched. A target this run merely
            // awaits (a pre-existing manual install, another
            // run's claim) is not cancelled: the run stops
            // waiting, counts the target cancelled for this
            // run, and the install continues under its
            // owner. Only this store's current target is
            // touched either way.
            cancelOwnedInstall(
                target.pkgName,
                target.generation,
                ClaimOwner.Store(entry.id, runId),
            )
        }
        job.cancel()
    }

    /**
     * Settles [pkgName]'s live claim at once when its
     * baseline read is still pending — the management
     * cancel path's immediate release, extended to every
     * claim owner. A pending baseline proves the owner
     * cannot have dispatched: every dispatch path awaits
     * the baseline first and re-checks the synchronous
     * cancel note after it (the bulk/store runners in
     * [runMangaInstall]/[runAnimeInstall], the manual
     * single-tap path through those same runners, the
     * management screens through their claim-cancelled
     * check, which also reads the completed deferred) —
     * so with the note already recorded, nothing this
     * claim dispatched can land, and holding the row
     * "Installing" for a hung read's full bound would
     * only delay a settle whose outcome is already
     * certain. The release is first-release-wins under
     * the identity guard, so the owner's post-await
     * re-check and finally keep accounting correct: the
     * owner counts Cancelled from the note and the
     * settled truth this release recorded, with no
     * failure mark. A ready baseline settles nothing
     * here: dispatch may have happened, and only the
     * owner's witnessed settle can tell. Callers note
     * the cancel (and issue any installer cancel, which
     * must reach the still-claimed package) before
     * calling this.
     */
    fun releaseClaimIfBaselinePending(pkgName: String) {
        val claim = synchronized(installLock) {
            val deferred = inFlightInstalls[pkgName] ?: return
            val baseline = claimBaselines[pkgName] ?: return
            if (baseline.isCompleted) return
            InstallClaim(
                deferred,
                owner = false,
                baseline,
                generation = claimGenerations[pkgName] ?: -1L,
                ownerKind = claimOwners[pkgName] ?: ClaimOwner.Management,
                tierWitness = claimTierWitnesses[pkgName] ?: AtomicBoolean(false),
            )
        }
        releaseInstall(pkgName, claim, success = false, recordFailure = false)
    }

    /**
     * Cancels one in-flight extension install from its
     * sources-room row. The same path as a management
     * Cancel: note the cancel first (so whichever owner
     * settles the claim — a bulk run or a management
     * screen — records no failure), then cancel through
     * the owning side's manager, which reaches the
     * installer entry (abandoned session, flagged Shizuku
     * entry) or the download still in flight. With a
     * ready baseline the entry's own terminal step
     * settles the claim; with the baseline still pending
     * nothing was dispatched and the claim settles at
     * once instead ([releaseClaimIfBaselinePending]).
     */
    fun cancelExtensionInstall(pkgName: String) {
        // The note lands synchronously, before any
        // installer cancel: it is the tombstone an owner
        // still in its baseline window re-checks before
        // dispatching, and the installer's own cancel has
        // nothing to reach before a download exists.
        noteInstallCancelled(pkgName)
        // The installer cancel issues while this claim
        // still holds the package, so it can never reach
        // a fresher claim started after the immediate
        // release below; pre-dispatch it has nothing to
        // reach and is harmless.
        issueInstallerCancel(pkgName)
        releaseClaimIfBaselinePending(pkgName)
    }

    /**
     * Issues the installer-side cancel for [pkgName]
     * through the owning side's manager. Callers note the
     * cancel first ([cancelExtensionInstall] directly, a
     * run Stop through its generation-checked note in
     * [cancelOwnedInstall]).
     */
    private fun issueInstallerCancel(pkgName: String) {
        val mangaManager = Injekt.get<MangaExtensionManager>()
        val animeManager = Injekt.get<AnimeExtensionManager>()
        // The active-install maps name the owning side
        // exactly; only a management-owned install (absent
        // from both maps) falls back to a flow lookup.
        val activeManga = synchronized(installLock) { activeMangaInstalls[pkgName] }
        if (activeManga != null) {
            mangaManager.cancelInstallUpdateExtension(activeManga)
            return
        }
        val activeAnime = synchronized(installLock) { activeAnimeInstalls[pkgName] }
        if (activeAnime != null) {
            animeManager.cancelInstallUpdateExtension(activeAnime)
            return
        }
        val manga = mangaManager.availableExtensionsFlow.value
            .firstOrNull { it.pkgName == pkgName }
            ?: mangaManager.installedExtensionsFlow.value
                .firstOrNull { it.pkgName == pkgName }
        if (manga != null) {
            mangaManager.cancelInstallUpdateExtension(manga)
            return
        }
        val anime = animeManager.availableExtensionsFlow.value
            .firstOrNull { it.pkgName == pkgName }
            ?: animeManager.installedExtensionsFlow.value
                .firstOrNull { it.pkgName == pkgName }
        anime?.let { animeManager.cancelInstallUpdateExtension(it) }
    }

    /**
     * Enable a store without installing anything, so the user can pick
     * individual extensions from its list. Never runs while a
     * download-all is in flight.
     */
    fun enableStoreOnly(entry: CommunityStore, enabledIds: Set<String>) {
        if (entry.id in enabledIds || entry.id in _enablingIds.value) return
        if (_progress.value != null) return
        scope.launch {
            try {
                val failure = enable(entry)
                if (failure != null) {
                    _failures.update { it + (entry.id to failure) }
                    return@launch
                }
                fetchSide(entry.side)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _failures.update { it + (entry.id to EnableFailure.InstallFailed) }
            }
        }
    }

    /** Re-fetch one store's side after its index came back empty. */
    fun retryStore(entry: CommunityStore) {
        if (entry.id in _fetchingStoreIds.value) return
        clearPrefetchFailures()
        _fetchingStoreIds.update { it + entry.id }
        scope.launch {
            try {
                fetchSide(entry.side)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // The store stays in its failed state with Retry visible.
            } finally {
                _fetchingStoreIds.update { it - entry.id }
            }
        }
    }

    /** Install a single extension from a store's list. */
    fun installExtension(entry: CommunityStore, pkgName: String, enabledIds: Set<String>) {
        if (_progress.value != null) return
        // Claim synchronously, before any suspension: the row's
        // Install disables at once, and a download-all or store
        // run reaching this package meanwhile awaits this claim's
        // outcome instead of installing in parallel.
        val claim = claimInstall(pkgName, ClaimOwner.Manual)
        if (!claim.owner) return
        scope.launch {
            var settled = false
            try {
                if (entry.id !in enabledIds) {
                    val failure = enable(entry)
                    if (failure != null) {
                        _failures.update { it + (entry.id to failure) }
                        // The store never enabled, so the package
                        // itself did not fail; awaiters still get
                        // the honest "not installed" outcome.
                        releaseInstall(pkgName, claim, success = false, recordFailure = false)
                        settled = true
                        return@launch
                    }
                }
                when (entry.side) {
                    CommunityStore.Side.MANGA -> {
                        val manager = Injekt.get<MangaExtensionManager>()
                        fetchSide(entry.side)
                        val extension = manager.availableExtensionsFlow.first()
                            .firstOrNull { it.pkgName == pkgName }
                        if (extension != null) {
                            // A single explicit tap stays the user's
                            // own choice: no tier gate on this path.
                            runMangaInstall(extension, claim, tierGated = false)
                        } else {
                            releaseInstall(pkgName, claim, success = false)
                            false
                        }
                    }

                    CommunityStore.Side.ANIME -> {
                        val manager = Injekt.get<AnimeExtensionManager>()
                        fetchSide(entry.side)
                        val extension = manager.availableExtensionsFlow.first()
                            .firstOrNull { it.pkgName == pkgName }
                        if (extension != null) {
                            runAnimeInstall(extension, claim, tierGated = false)
                        } else {
                            releaseInstall(pkgName, claim, success = false)
                            false
                        }
                    }
                }
                // Every path above settled the claim, which is
                // where the failure mark is recorded.
                settled = true
            } catch (e: CancellationException) {
                if (!settled) {
                    releaseInstall(pkgName, claim, success = false, recordFailure = false)
                }
                throw e
            } catch (_: Exception) {
                if (!settled) {
                    releaseInstall(pkgName, claim, success = false)
                }
            }
        }
    }

    /** Fetches one side's store indexes, bounded so it can never hang. */
    suspend fun fetchSide(side: CommunityStore.Side) {
        // Bounded so a hung connection can never wedge progress:
        // on timeout the side still counts as fetched, and empty
        // stores read as failed with Retry instead of loading forever.
        withTimeoutOrNull(FETCH_TIMEOUT_MS) {
            when (side) {
                CommunityStore.Side.MANGA -> Injekt.get<MangaExtensionManager>()
                    .findAvailableExtensions()

                CommunityStore.Side.ANIME -> Injekt.get<AnimeExtensionManager>()
                    .findAvailableExtensions()
            }
        }
        noteFetched(side)
    }

    /**
     * Exact pre-tap total: applies the same curation to enabled stores'
     * live lists plus read-only index fetches for stores that are not
     * enabled yet (nothing is added or installed). [PlanCount.complete]
     * is false when a store index could not be read, so the UI can
     * fall back to non-count wording instead of a wrong number.
     */
    suspend fun countPlan(
        enabledIds: Set<String>,
        mangaAvailable: List<MangaExtension.Available>,
        animeAvailable: List<AnimeExtension.Available>,
        mangaInstalledPkgs: Set<String>,
        animeInstalledPkgs: Set<String>,
    ): PlanCount {
        var complete = true
        val mangaPool = mangaAvailable.toMutableList()
        val animePool = animeAvailable.toMutableList()
        recommendedEntries
            .filter { it.id !in enabledIds }
            .forEach { entry ->
                when (entry.side) {
                    CommunityStore.Side.MANGA -> {
                        val fetched = prefetchedManga[entry.id] ?: if (entry.id in prefetchFailed) {
                            null
                        } else {
                            fetchManga(entry).also {
                                if (it != null) {
                                    prefetchedManga[entry.id] = it
                                } else {
                                    prefetchFailed += entry.id
                                }
                            }
                        }
                        if (fetched == null) complete = false else mangaPool += fetched
                    }

                    CommunityStore.Side.ANIME -> {
                        val fetched = prefetchedAnime[entry.id] ?: if (entry.id in prefetchFailed) {
                            null
                        } else {
                            fetchAnime(entry).also {
                                if (it != null) {
                                    prefetchedAnime[entry.id] = it
                                } else {
                                    prefetchFailed += entry.id
                                }
                            }
                        }
                        if (fetched == null) complete = false else animePool += fetched
                    }
                }
            }
        val mangaTargets = curatedMangaTargets(mangaPool, mangaInstalledPkgs)
        val animeTargets = curatedAnimeTargets(animePool, animeInstalledPkgs)
        val contributingStores = (
            mangaTargets.mapNotNull { target ->
                recommendedEntries.firstOrNull { entry ->
                    entry.side == CommunityStore.Side.MANGA && belongsTo(target.store, entry)
                }?.id
            } +
                animeTargets.mapNotNull { target ->
                    recommendedEntries.firstOrNull { entry ->
                        entry.side == CommunityStore.Side.ANIME && belongsTo(target.store, entry)
                    }?.id
                }
            ).toSet()
        return PlanCount(
            extensions = mangaTargets.size + animeTargets.size,
            stores = contributingStores.size,
            complete = complete,
        )
    }

    data class PlanCount(
        val extensions: Int,
        val stores: Int,
        val complete: Boolean,
    )

    private suspend fun fetchManga(entry: CommunityStore): List<MangaExtension.Available>? {
        return try {
            // Bounded: a hung index read degrades the plan count to
            // non-count wording instead of wedging it.
            withTimeoutOrNull(PREFETCH_TIMEOUT_MS) {
                val service = Injekt.get<MangaExtensionStoreService>()
                val store = service.fetch(entry.storeUrl).getOrNull()
                    ?: return@withTimeoutOrNull null
                service.getExtensions(store).getOrNull()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    private suspend fun fetchAnime(entry: CommunityStore): List<AnimeExtension.Available>? {
        return try {
            withTimeoutOrNull(PREFETCH_TIMEOUT_MS) {
                val service = Injekt.get<AnimeExtensionStoreService>()
                val store = service.fetch(entry.storeUrl).getOrNull()
                    ?: return@withTimeoutOrNull null
                service.getExtensions(store).getOrNull()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    /** Adds the store; returns the failure to show, or null on success. */
    private suspend fun enable(entry: CommunityStore): EnableFailure? {
        _enablingIds.update { it + entry.id }
        try {
            // Bounded: a hung store-add counts as one failed store
            // and the run continues with the rest.
            val result = withTimeoutOrNull(ENABLE_TIMEOUT_MS) {
                when (entry.side) {
                    CommunityStore.Side.ANIME -> Injekt.get<AddAnimeExtensionStore>()(entry.storeUrl)
                    CommunityStore.Side.MANGA -> Injekt.get<AddMangaExtensionStore>()(entry.storeUrl)
                }
            }
            if (result == null) return EnableFailure.Network("timeout")
            return result.fold(
                onSuccess = { null },
                onFailure = { throwable ->
                    EnableFailure.Network(throwable.message ?: "unknown error")
                },
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return EnableFailure.Network(e.message ?: "unknown error")
        } finally {
            _enablingIds.update { it - entry.id }
        }
    }

    /** How one claimed install settled, for honest run accounting. */
    private enum class InstallOutcome {
        Installed,
        Failed,

        // Blocked at the package-install step by a mid-run tier lowering.
        SkippedByTier,

        // Stopped by the user: neither installed nor failed.
        Cancelled,
    }

    /**
     * The install flow for one manga target. A
     * download-all (Bulk) claim first reattaches to the
     * system download its persisted record names — the
     * download a dead process left in DownloadManager —
     * and only downloads fresh when there is nothing to
     * reattach to; the fresh download's id is persisted
     * at enqueue, before anything can die. Store and
     * manual claims own no record and always download
     * fresh, exactly as before.
     */
    private fun mangaInstallFlow(
        manager: MangaExtensionManager,
        extension: MangaExtension.Available,
        claim: InstallClaim,
    ): Flow<InstallStep> {
        val bulk = claim.ownerKind is ClaimOwner.Bulk
        if (bulk) {
            val resumeId = synchronized(recordLock) {
                activeRunRecord?.downloadIds?.get("m:${extension.pkgName}")
            }
            if (resumeId != null) {
                manager.resumeInstallExtension(extension, resumeId)?.let { return it }
                updateRunRecord {
                    it.copy(downloadIds = it.downloadIds - "m:${extension.pkgName}")
                }
            }
        }
        return manager.installExtension(extension) { downloadId ->
            if (bulk) {
                updateRunRecord {
                    it.copy(
                        downloadIds = it.downloadIds +
                            ("m:${extension.pkgName}" to downloadId),
                    )
                }
            }
        }
    }

    /** Anime twin of [mangaInstallFlow]. */
    private fun animeInstallFlow(
        manager: AnimeExtensionManager,
        extension: AnimeExtension.Available,
        claim: InstallClaim,
    ): Flow<InstallStep> {
        val bulk = claim.ownerKind is ClaimOwner.Bulk
        if (bulk) {
            val resumeId = synchronized(recordLock) {
                activeRunRecord?.downloadIds?.get("a:${extension.pkgName}")
            }
            if (resumeId != null) {
                manager.resumeInstallExtension(extension, resumeId)?.let { return it }
                updateRunRecord {
                    it.copy(downloadIds = it.downloadIds - "a:${extension.pkgName}")
                }
            }
        }
        return manager.installExtension(extension) { downloadId ->
            if (bulk) {
                updateRunRecord {
                    it.copy(
                        downloadIds = it.downloadIds +
                            ("a:${extension.pkgName}" to downloadId),
                    )
                }
            }
        }
    }

    private suspend fun installManga(
        extension: MangaExtension.Available,
        ownerKind: ClaimOwner,
    ): InstallOutcome {
        // Synchronous claim: a package already installing (single
        // store run, download-all, or a row tap racing either) is
        // never installed twice in parallel. A non-owner awaits
        // the in-flight install's real outcome, so a download-all
        // summary counts it only when it actually installed. The
        // wait is bounded: an owner that never settles counts as
        // failed here and the run moves on instead of stalling.
        // The run target (package + claim generation + owned)
        // is recorded synchronously at the claim, so the
        // run's Stop can cancel exactly the claim it owns.
        val claim = claimInstall(extension.pkgName, ownerKind)
        recordRunTarget(ownerKind, extension.pkgName, claim)
        if (!claim.owner) {
            val installed = withTimeoutOrNull(INSTALL_TIMEOUT_MS) { claim.deferred.await() }
            // Same accounting order as the owner: Installed
            // outranks everything, an explicit cancel
            // outranks tier attribution, and a settle the
            // owner's tier gate kept from landing counts
            // SkippedByTier here too (the release recorded
            // the witness before completing the deferred).
            // A wedged owner past the bound records no
            // witness yet, so its eventual tier attribution
            // cannot reach this awaiter — the same bounded
            // residual as a landing after the bound.
            return when {
                installed == true -> InstallOutcome.Installed

                // Owner wedged past the bound but the package
                // landed: the witness outranks the timeout.
                installed == null &&
                    landedSinceClaim(extension.pkgName, claim) ->
                    InstallOutcome.Installed

                isUserCancelled(extension.pkgName) -> InstallOutcome.Cancelled

                installed == false &&
                    claimSettledTierBlocked(extension.pkgName, claim) ->
                    InstallOutcome.SkippedByTier

                else -> InstallOutcome.Failed
            }
        }
        return runMangaInstall(extension, claim, tierGated = true)
    }

    /**
     * Runs a claimed manga install and settles its claim. When
     * [tierGated] (bulk runs only — a single explicit tap stays
     * the user's own choice), the content tier is re-checked
     * immediately before the package-install step: lowering the
     * setting while the download is in flight aborts the install
     * (the downloaded file is cleaned up by the install flow's
     * own completion handling) and settles as
     * [InstallOutcome.SkippedByTier], never as an install the
     * lowered tier then hides.
     */
    private suspend fun runMangaInstall(
        extension: MangaExtension.Available,
        claim: InstallClaim,
        tierGated: Boolean,
    ): InstallOutcome {
        var success = false
        var cancelled = false
        var timedOut = false
        var userCancelled = false
        // The owner's last emitted step, tracked per claim: a
        // cancel that settles before the installed-extensions
        // flow catches up must still count a package whose
        // Installed step already emitted as landed.
        var lastStep: InstallStep? = null
        val tierBlocked = AtomicBoolean(false)
        // The tier witness the release actually recorded,
        // set in the finally: the return accounting reads
        // this, never the live gate flag, so a gate firing
        // after the release cannot diverge owner from
        // awaiter.
        var tierRecorded = false
        val tierGate: () -> Boolean = {
            val permitted = mangaPermittedAtCurrentTier(extension)
            if (!permitted) tierBlocked.set(true)
            permitted
        }
        // Register the gate and the active entry only
        // while this claim still holds the package: a
        // claim the cancel path settled during the
        // baseline window (its owner reaching this runner
        // afterwards, as a manual install still enabling
        // its store can) must never overwrite a fresher
        // claim's gate or active entry — the fresher
        // install would be judged by this dead claim's
        // gate. A claim no longer live dispatches nothing
        // below (the cancel note bars it), so skipping
        // registration loses nothing.
        val claimLive = synchronized(installLock) {
            val live = inFlightInstalls[extension.pkgName] === claim.deferred
            if (live) activeMangaInstalls[extension.pkgName] = extension
            live
        }
        if (tierGated && claimLive) InstallTierGate.register(extension.pkgName, tierGate)
        try {
            // The witness baseline is read on IO at claim
            // time; the install dispatches only after it
            // lands, so the baseline always predates any
            // landing this claim could produce. A failed
            // (or hung, bounded as failed) read dispatches
            // nothing: its witnesses prove nothing, so the
            // finally settles Error and releases the claim
            // instead of wedging here. A Cancel tapped in
            // the baseline window is re-checked after the
            // await (and before it, so an already-noted
            // cancel settles at once): the note is recorded
            // synchronously by every Cancel path, while
            // the installer's own cancel has nothing to
            // reach before dispatch — without the re-check
            // the install would dispatch and land against
            // the explicit Cancel. A cancelled claim
            // settles Cancelled with no failure mark; an
            // explicit cancel outranks a failed baseline.
            var dispatch = !isUserCancelled(extension.pkgName)
            if (dispatch) {
                dispatch = claim.awaitBaseline() !is BaselineRead.Failed &&
                    !isUserCancelled(extension.pkgName)
            }
            if (dispatch) {
                val manager = Injekt.get<MangaExtensionManager>()
                val finished = withTimeoutOrNull(INSTALL_TIMEOUT_MS) {
                    mangaInstallFlow(manager, extension, claim).collect { step ->
                        lastStep = step
                        if (step == InstallStep.Installed) success = true
                        // No collector-side belt: the installer's
                        // own gate checks (before the write, before
                        // the commit) and its tier observer stop a
                        // mid-install lowering, and the gate stays
                        // registered until the installer entry
                        // settles. Cancelling from here on the
                        // Installing step would detach the gate
                        // from an entry still installing.
                    }
                    true
                }
                if (finished == null) timedOut = true
            }
        } catch (e: CancellationException) {
            cancelled = true
            throw e
        } catch (_: Exception) {
            success = false
        } finally {
            // Deferred while the installer entry is active:
            // the entry's own settle removes the gate.
            if (tierGated) InstallTierGate.unregister(extension.pkgName, tierGate)
            // Stop during a commit still executing: wait for
            // the entry to settle before witnessing, or a
            // package landing a moment later counts as not
            // installed. The package stays in
            // activeMangaInstalls through the wait: Stop
            // pressed inside the wait window must still
            // find it there to note the cancel and cancel
            // the entry — removing it first left Stop with
            // nothing to reach, the entry running on, and
            // this settle counting Failed minutes later.
            // With the entry cancelled, its settle breaks
            // the wait at once.
            if ((cancelled || timedOut) && !success) {
                awaitEntrySettleForWitness(extension.pkgName)
            }
            // Re-read after the wait: a Stop that landed
            // during it noted the cancel after any earlier
            // read, and this settle must count the package
            // stopped, never failed. The package stays in
            // activeMangaInstalls until after the release
            // below, so a Stop landing in this window still
            // finds it there to note the cancel.
            userCancelled = isUserCancelled(extension.pkgName)
            // Tier attribution at the witness cap: an entry
            // still queued when the cap broke will be judged
            // by its gate at activation, minutes after this
            // owner returns — too late to count the run
            // SkippedByTier. Consulting the gate once here,
            // while the entry is still active, attributes
            // the block the tier in force already imposes;
            // a later tier rise that lets the entry land
            // shows on its row, as any landing after the
            // cap does.
            if (tierGated &&
                timedOut &&
                !userCancelled &&
                InstallTierGate.hasActiveEntry(extension.pkgName)
            ) {
                tierGate()
            }
            // Every settle runs the landed witness — Error
            // settles included: a package that landed despite
            // its Error step (result lost after the commit)
            // counts Installed, never failed. The witnesses
            // include a synchronous package check: the
            // installed flow can lag an Installed step, and a
            // step emitted after this collector left is one
            // nobody collected. Presence witnesses are
            // version-aware against the claim baseline, so an
            // update's old version never proves a landing.
            val outcome = success ||
                lastStep == InstallStep.Installed ||
                Injekt.get<MangaExtensionManager>().installedExtensionsFlow.value
                    .any {
                        it.pkgName == extension.pkgName &&
                            versionProvesLanding(it.versionCode, claim)
                    } ||
                landedSinceClaim(extension.pkgName, claim)
            // Final cancel re-read immediately before the
            // failure mark is recorded: a Stop landing after
            // the re-read above but before this release must
            // still settle Cancelled, never Failed.
            userCancelled = isUserCancelled(extension.pkgName)
            // Account from the release's settled truth, not
            // the vars above: the release re-reads the
            // landed witness (a package landing between
            // the read above and the release counts
            // Installed here exactly as every awaiter
            // counts it), records the tier witness
            // awaiters consult (a gate firing after the
            // release records none and counts on neither
            // side), and — when the cancel path settled
            // this claim first — answers with that
            // settle's recorded outcome.
            val releaseOutcome = releaseInstall(
                extension.pkgName,
                claim,
                success = outcome,
                recordFailure = !cancelled && !tierBlocked.get() && !userCancelled,
                tierBlocked = tierBlocked.get(),
            )
            success = releaseOutcome.effectiveSuccess
            tierRecorded = releaseOutcome.tierBlockedRecorded
            synchronized(installLock) {
                // Identity-guarded: a claim the cancel path
                // settled while this owner was still in its
                // baseline window may already have a fresher
                // claim registered here; this stale finally
                // must never remove the fresher claim's
                // entry (Stop and row Cancel reach the
                // install through it).
                val live = inFlightInstalls[extension.pkgName]
                if (live == null || live === claim.deferred) {
                    activeMangaInstalls.remove(extension.pkgName)
                }
            }
            // A Stop that landed during the release itself
            // noted the cancel too late for the release's
            // own check (or cancelled this job after the
            // active maps were read): its mark is cleared
            // here so a stopped install never keeps one.
            if (!success &&
                (
                    isUserCancelled(extension.pkgName) ||
                        !currentCoroutineContext().isActive
                    )
            ) {
                userCancelled = true
                _failedPkgs.update { it - extension.pkgName }
            }
        }
        // Installed outranks everything: a package that
        // landed counts installed however the settle raced.
        // An explicit user Stop outranks tier attribution:
        // a Stop landing after the gate consult above is
        // the truer account (the tier block still kept the
        // package from landing; the summary counts the
        // user's stop). SkippedByTier is counted only when
        // the gate kept the package from landing and no
        // Stop intervened.
        val outcome = when {
            success -> InstallOutcome.Installed
            userCancelled || isUserCancelled(extension.pkgName) -> InstallOutcome.Cancelled
            tierRecorded -> InstallOutcome.SkippedByTier
            else -> InstallOutcome.Failed
        }
        // A Stop landing after the finally's late clear but
        // before this re-read settles Cancelled here; its
        // failure mark (recorded before the Stop was
        // noted) clears now, in the return path. Only a
        // Cancelled outcome clears: a Failed outcome keeps
        // its mark, and an Installed outcome's mark was
        // already cleared by the release's witness. The
        // clear is skipped while a newer claim for the
        // package is in flight, so it can never wipe a
        // mark the newer claim owns.
        if (outcome == InstallOutcome.Cancelled) {
            synchronized(installLock) {
                if (extension.pkgName !in inFlightInstalls) {
                    _failedPkgs.update { it - extension.pkgName }
                }
            }
        }
        return outcome
    }

    private suspend fun installAnime(
        extension: AnimeExtension.Available,
        ownerKind: ClaimOwner,
    ): InstallOutcome {
        // Same synchronous claim as installManga: never install
        // one package twice in parallel; await the real outcome,
        // bounded so a wedged owner can never stall the run.
        val claim = claimInstall(extension.pkgName, ownerKind)
        recordRunTarget(ownerKind, extension.pkgName, claim)
        if (!claim.owner) {
            val installed = withTimeoutOrNull(INSTALL_TIMEOUT_MS) { claim.deferred.await() }
            // Same accounting order as installManga's
            // awaiter, tier witness included.
            return when {
                installed == true -> InstallOutcome.Installed

                // Owner wedged past the bound but the package
                // landed: the witness outranks the timeout.
                installed == null &&
                    landedSinceClaim(extension.pkgName, claim) ->
                    InstallOutcome.Installed

                isUserCancelled(extension.pkgName) -> InstallOutcome.Cancelled

                installed == false &&
                    claimSettledTierBlocked(extension.pkgName, claim) ->
                    InstallOutcome.SkippedByTier

                else -> InstallOutcome.Failed
            }
        }
        return runAnimeInstall(extension, claim, tierGated = true)
    }

    /** Anime twin of [runMangaInstall]. */
    private suspend fun runAnimeInstall(
        extension: AnimeExtension.Available,
        claim: InstallClaim,
        tierGated: Boolean,
    ): InstallOutcome {
        var success = false
        var cancelled = false
        var timedOut = false
        var userCancelled = false
        // Anime twin of runMangaInstall's per-claim last step.
        var lastStep: InstallStep? = null
        val tierBlocked = AtomicBoolean(false)
        // Anime twin of runMangaInstall's recorded tier
        // witness: the return accounting reads this, never
        // the live gate flag.
        var tierRecorded = false
        val tierGate: () -> Boolean = {
            val permitted = animePermittedAtCurrentTier(extension)
            if (!permitted) tierBlocked.set(true)
            permitted
        }
        // Same live-claim registration guard as
        // runMangaInstall: a claim settled by the cancel
        // path during its baseline window never overwrites
        // a fresher claim's gate or active entry.
        val claimLive = synchronized(installLock) {
            val live = inFlightInstalls[extension.pkgName] === claim.deferred
            if (live) activeAnimeInstalls[extension.pkgName] = extension
            live
        }
        if (tierGated && claimLive) InstallTierGate.register(extension.pkgName, tierGate)
        try {
            // Same baseline ordering as runMangaInstall:
            // dispatch only after the IO baseline read, a
            // failed (or hung, bounded as failed) read
            // dispatches nothing, and a Cancel noted in
            // the baseline window settles Cancelled
            // without dispatching (explicit cancel
            // outranks a failed baseline).
            var dispatch = !isUserCancelled(extension.pkgName)
            if (dispatch) {
                dispatch = claim.awaitBaseline() !is BaselineRead.Failed &&
                    !isUserCancelled(extension.pkgName)
            }
            if (dispatch) {
                val manager = Injekt.get<AnimeExtensionManager>()
                val finished = withTimeoutOrNull(INSTALL_TIMEOUT_MS) {
                    animeInstallFlow(manager, extension, claim).collect { step ->
                        lastStep = step
                        if (step == InstallStep.Installed) success = true
                        // No collector-side belt: see runMangaInstall.
                    }
                    true
                }
                if (finished == null) timedOut = true
            }
        } catch (e: CancellationException) {
            cancelled = true
            throw e
        } catch (_: Exception) {
            success = false
        } finally {
            // Deferred while the installer entry is active:
            // the entry's own settle removes the gate.
            if (tierGated) InstallTierGate.unregister(extension.pkgName, tierGate)
            // Stop during a commit still executing: wait for
            // the entry to settle before witnessing, as in
            // runMangaInstall — the package stays in
            // activeAnimeInstalls through the wait so Stop
            // can still note and cancel it there, and the
            // cancel mark is re-read after the wait.
            if ((cancelled || timedOut) && !success) {
                awaitEntrySettleForWitness(extension.pkgName)
            }
            // Same settle discipline as runMangaInstall: the
            // package stays in activeAnimeInstalls until
            // after the release so a Stop in this window
            // still notes the cancel; the tier gate is
            // consulted once at the witness cap while its
            // entry is still active, attributing the block
            // before this owner returns; the cancel mark is
            // re-read immediately before the release, and a
            // Stop landing during the release clears any
            // mark it recorded.
            userCancelled = isUserCancelled(extension.pkgName)
            if (tierGated &&
                timedOut &&
                !userCancelled &&
                InstallTierGate.hasActiveEntry(extension.pkgName)
            ) {
                tierGate()
            }
            // Same landed witnesses as runMangaInstall on
            // every settle, including the synchronous package
            // check and the version-aware claim baseline.
            val outcome = success ||
                lastStep == InstallStep.Installed ||
                Injekt.get<AnimeExtensionManager>().installedExtensionsFlow.value
                    .any {
                        it.pkgName == extension.pkgName &&
                            versionProvesLanding(it.versionCode, claim)
                    } ||
                landedSinceClaim(extension.pkgName, claim)
            userCancelled = isUserCancelled(extension.pkgName)
            // Same settled-truth accounting as
            // runMangaInstall: the release's recorded
            // outcome and tier witness, never the
            // pre-release vars or the live gate flag.
            val releaseOutcome = releaseInstall(
                extension.pkgName,
                claim,
                success = outcome,
                recordFailure = !cancelled && !tierBlocked.get() && !userCancelled,
                tierBlocked = tierBlocked.get(),
            )
            success = releaseOutcome.effectiveSuccess
            tierRecorded = releaseOutcome.tierBlockedRecorded
            synchronized(installLock) {
                // Identity-guarded as in runMangaInstall: a
                // stale finally never removes a fresher
                // claim's active entry.
                val live = inFlightInstalls[extension.pkgName]
                if (live == null || live === claim.deferred) {
                    activeAnimeInstalls.remove(extension.pkgName)
                }
            }
            if (!success &&
                (
                    isUserCancelled(extension.pkgName) ||
                        !currentCoroutineContext().isActive
                    )
            ) {
                userCancelled = true
                _failedPkgs.update { it - extension.pkgName }
            }
        }
        // Same return accounting as runMangaInstall:
        // Installed outranks everything, an explicit user
        // Stop outranks tier attribution, and a Cancelled
        // outcome clears any failure mark a Stop landing
        // after the finally's late clear left behind
        // (skipped while a newer claim owns the package).
        val outcome = when {
            success -> InstallOutcome.Installed
            userCancelled || isUserCancelled(extension.pkgName) -> InstallOutcome.Cancelled
            tierRecorded -> InstallOutcome.SkippedByTier
            else -> InstallOutcome.Failed
        }
        if (outcome == InstallOutcome.Cancelled) {
            synchronized(installLock) {
                if (extension.pkgName !in inFlightInstalls) {
                    _failedPkgs.update { it - extension.pkgName }
                }
            }
        }
        return outcome
    }

    // ---- Curation -------------------------------------------------------

    /**
     * The one manga curation predicate, shared by the install
     * plan, store membership, and every per-install tier
     * re-check, so the three can never drift apart. An index
     * that declares no warning lists as SAFE, but the APK can
     * still fail closed as NSFW once installed — bulk installs
     * skip unspecified extensions below ALL instead of
     * installing sources the tier then hides. Manual installs
     * from the store list stay the user's own choice and never
     * consult this.
     */
    private fun mangaPermitted(
        extension: MangaExtension.Available,
        tier: MangaContentTier,
    ): Boolean {
        return extension.contentWarning in tier.enabledWarnings() &&
            (tier == MangaContentTier.ALL || extension.warningSpecified)
    }

    /**
     * Whether a bulk install may still install [extension] at
     * the content tier in force right now — the per-install
     * re-check, reading the live tier through [mangaPermitted]
     * so a mid-run tier change and a fresh plan always agree.
     */
    private fun mangaPermittedAtCurrentTier(extension: MangaExtension.Available): Boolean {
        return mangaPermitted(
            extension,
            Injekt.get<SourcePreferences>().mangaContentTier(),
        )
    }

    /**
     * The one anime curation predicate, warning-aware exactly
     * like [mangaPermitted]: one content setting drives both
     * sides, so MIXED anime extensions pass below ALL, NSFW
     * ones only at the highest tier, with the same
     * unspecified-warning skip as manga below it. The
     * per-install InstallTierGate witness reads this through
     * [animePermittedAtCurrentTier], so plan and per-install
     * re-check always agree.
     */
    private fun animePermitted(
        extension: AnimeExtension.Available,
        tier: MangaContentTier,
    ): Boolean {
        return extension.contentWarning in tier.enabledWarnings() &&
            (tier == MangaContentTier.ALL || extension.warningSpecified)
    }

    /** Anime twin of [mangaPermittedAtCurrentTier]. */
    private fun animePermittedAtCurrentTier(extension: AnimeExtension.Available): Boolean {
        return animePermitted(
            extension,
            Injekt.get<SourcePreferences>().mangaContentTier(),
        )
    }

    internal fun curatedMangaTargets(
        available: List<MangaExtension.Available>,
        installedPkgs: Set<String>,
        entry: CommunityStore? = null,
    ): List<MangaExtension.Available> {
        val sourcePreferences = Injekt.get<SourcePreferences>()
        val tier = sourcePreferences.mangaContentTier()
        val enabledLangs = sourcePreferences.enabledLanguages().get()
        val entries = if (entry != null) listOf(entry) else recommendedEntries
        val seenPkgs = mutableSetOf<String>()
        return entries
            .filter { it.side == CommunityStore.Side.MANGA }
            .flatMap { storeEntry ->
                available
                    .filter { belongsTo(it.store, storeEntry) }
                    .filter { mangaPermitted(it, tier) }
                    .sortedWith(
                        compareBy<MangaExtension.Available> { langRank(it.lang, enabledLangs) }
                            .thenBy { it.name.lowercase() },
                    )
                    .take(MAX_EXTENSIONS_PER_STORE)
            }
            .filter { it.pkgName !in installedPkgs && seenPkgs.add(it.pkgName) }
    }

    internal fun curatedAnimeTargets(
        available: List<AnimeExtension.Available>,
        installedPkgs: Set<String>,
        entry: CommunityStore? = null,
    ): List<AnimeExtension.Available> {
        val sourcePreferences = Injekt.get<SourcePreferences>()
        // One content setting drives both sides: MIXED anime
        // extensions pass below ALL, NSFW ones only at the
        // highest tier.
        val tier = sourcePreferences.mangaContentTier()
        val enabledLangs = sourcePreferences.enabledLanguages().get()
        val entries = if (entry != null) listOf(entry) else recommendedEntries
        val seenPkgs = mutableSetOf<String>()
        return entries
            .filter { it.side == CommunityStore.Side.ANIME }
            .flatMap { storeEntry ->
                available
                    .filter { belongsTo(it.store, storeEntry) }
                    .filter { animePermitted(it, tier) }
                    .sortedWith(
                        compareBy<AnimeExtension.Available> { langRank(it.lang, enabledLangs) }
                            .thenBy { it.name.lowercase() },
                    )
                    .take(MAX_EXTENSIONS_PER_STORE)
            }
            .filter { it.pkgName !in installedPkgs && seenPkgs.add(it.pkgName) }
    }

    /**
     * Curated membership of one store, installed ones included.
     * Membership mirrors the install plan exactly — including the
     * unspecified-warning skip below ALL — so a store can always
     * reach "installed" by installing what the plan offers.
     */
    internal fun curatedMangaMembers(
        available: List<MangaExtension.Available>,
        entry: CommunityStore,
    ): List<MangaExtension.Available> {
        val sourcePreferences = Injekt.get<SourcePreferences>()
        val tier = sourcePreferences.mangaContentTier()
        val enabledLangs = sourcePreferences.enabledLanguages().get()
        return available
            .filter { belongsTo(it.store, entry) }
            .filter { mangaPermitted(it, tier) }
            .sortedWith(
                compareBy<MangaExtension.Available> { langRank(it.lang, enabledLangs) }
                    .thenBy { it.name.lowercase() },
            )
            .take(MAX_EXTENSIONS_PER_STORE)
    }

    internal fun curatedAnimeMembers(
        available: List<AnimeExtension.Available>,
        entry: CommunityStore,
    ): List<AnimeExtension.Available> {
        val sourcePreferences = Injekt.get<SourcePreferences>()
        val tier = sourcePreferences.mangaContentTier()
        val enabledLangs = sourcePreferences.enabledLanguages().get()
        return available
            .filter { belongsTo(it.store, entry) }
            .filter { animePermitted(it, tier) }
            .sortedWith(
                compareBy<AnimeExtension.Available> { langRank(it.lang, enabledLangs) }
                    .thenBy { it.name.lowercase() },
            )
            .take(MAX_EXTENSIONS_PER_STORE)
    }

    private fun belongsTo(
        store: mihon.domain.extension.manga.model.MangaExtensionStore,
        entry: CommunityStore,
    ): Boolean {
        return CommunityStoreMatcher.extensionBelongsTo(
            entry = entry,
            storeIndexUrl = store.indexUrl,
            storeExtensionListUrl = store.extensionListUrl,
            storeSigningKey = store.signingKey,
        )
    }

    private fun belongsTo(
        store: mihon.domain.extension.anime.model.AnimeExtensionStore,
        entry: CommunityStore,
    ): Boolean {
        return CommunityStoreMatcher.extensionBelongsTo(
            entry = entry,
            storeIndexUrl = store.indexUrl,
            storeExtensionListUrl = store.extensionListUrl,
            storeSigningKey = store.signingKey,
        )
    }

    private fun langRank(lang: String, enabledLangs: Set<String>): Int {
        // Trimmed on both sides, matching isLanguageEnabled:
        // a store shipping "en " must rank as English (not
        // fall into the unranked tail past the per-store
        // cap), and a legacy stored "en " must keep covering
        // "en" extensions.
        val normalized = lang.trim().lowercase()
        // "all" is tested before the match: the default
        // enabled set always contains "all", so matching
        // first would rank every multi-language extension
        // 0 — level with the user's own languages — and
        // the rank-1 arm would never fire. Multi-language
        // extensions rank after the user's languages but
        // before the unranked tail (an "all"-only enabled
        // set still gets them ahead of rank 2).
        if (normalized == "all") return 1
        val base = normalized.substringBefore('-')
        val matches = enabledLangs.any { enabled ->
            val candidate = enabled.trim().lowercase()
            candidate == normalized || candidate.substringBefore('-') == base
        }
        return if (matches) 0 else 2
    }
}

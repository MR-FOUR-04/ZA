package eu.kanade.tachiyomi.extension.manga.installer

import android.app.Service
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.annotation.CallSuper
import androidx.core.content.pm.PackageInfoCompat
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.crash.CrashReporter
import eu.kanade.tachiyomi.extension.InstallStep
import eu.kanade.tachiyomi.extension.InstallTierGate
import eu.kanade.tachiyomi.extension.manga.MangaExtensionManager
import eu.kanade.tachiyomi.extension.manga.util.MangaExtensionLoader
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import logcat.LogPriority
import tachiyomi.core.common.util.system.logcat
import uy.kohesive.injekt.injectLazy
import java.util.Collections
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * One queue-time baseline reading for the watchdog's
 * landed witness. [Absent] and [Present] are sound witness
 * inputs; [Failed] — the package-manager or archive read
 * threw anything but name-not-found — proves nothing and
 * must never read as [Absent]: a failed update still has
 * its old version installed, and absent semantics would
 * settle it Installed. Entries with a [Failed] baseline
 * settle Error without installing.
 */
sealed interface BaselineRead {
    data object Absent : BaselineRead

    data class Present(val versionCode: Long) : BaselineRead

    data object Failed : BaselineRead
}

/**
 * Base implementation class for extension installer. To be used inside a foreground [Service].
 */
abstract class InstallerManga(private val service: Service) {

    private val extensionManager: MangaExtensionManager by injectLazy()
    private val sourcePreferences: SourcePreferences by injectLazy()

    private val tierScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private var waitingInstall = AtomicReference<Entry>(null)
    private val queue = Collections.synchronizedList(mutableListOf<Entry>())

    // Settle watchdog for the active entry: an entry whose
    // result never arrives (PackageInstaller broadcast lost
    // while this service stays alive, a Shizuku exec wedged
    // past the install bound) would otherwise hold the queue,
    // the foreground notification, and its tier gate forever.
    private val watchdogJob = AtomicReference<Job?>(null)

    // Set when the service is settling everything and
    // stopping (system FGS timeout, service-start
    // watchdog, destroy): checkQueue must never activate a
    // fresh entry under a service that is going away.
    private val shuttingDown = AtomicBoolean(false)

    // The tier collector calls the open cancelEntry: it must
    // not start during base construction, when subclass
    // state it can touch is still uninitialized. It starts
    // once, from the first addToQueue — after construction
    // has completed and before any entry can activate.
    private val tierCollectorStarted = AtomicBoolean(false)

    /**
     * Installer readiness. If false, queue check will not run.
     *
     * @see checkQueue
     */
    abstract var ready: Boolean

    /**
     * Add an item to install queue.
     *
     * @param downloadId Download ID as known by [MangaExtensionManager]
     * @param uri Uri of APK to install
     */
    fun addToQueue(downloadId: Long, uri: Uri, pkgName: String? = null) {
        startTierCollectorOnce()
        // Baseline for the watchdog's landed witness, captured
        // before this entry installs: package presence at
        // settle time only proves this entry landed when the
        // version differs from the baseline (or the package
        // was absent), so a failed update's old version never
        // counts as a landing. The reading parses private
        // extension archives, so it runs on IO — addToQueue
        // arrives on the service's main thread — and each
        // processEntry awaits it before any step that could
        // land the package, keeping the baseline strictly
        // pre-install.
        val baselineDeferred = CompletableDeferred<BaselineRead>()
        tierScope.launch {
            baselineDeferred.complete(readBaseline(pkgName))
        }
        queue.add(
            Entry(
                downloadId,
                uri,
                pkgName,
                baselineDeferred = baselineDeferred,
            ),
        )
        checkQueue()
    }

    /**
     * The package's current version code — the higher of the
     * shared (package manager) and private (loader) readings,
     * mirroring the loader's own shared/private selection —
     * or null when the package is not installed.
     */
    private fun versionCodeNow(pkgName: String): Long? {
        val shared = try {
            PackageInfoCompat.getLongVersionCode(
                service.packageManager.getPackageInfo(pkgName, 0),
            )
        } catch (e: PackageManager.NameNotFoundException) {
            null
        }
        val private = MangaExtensionLoader
            .getMangaExtensionPackageInfoFromPkgName(service, pkgName)
            ?.let { PackageInfoCompat.getLongVersionCode(it) }
        return listOfNotNull(shared, private).maxOrNull()
    }

    /**
     * The queue-time baseline reading: [versionCodeNow] as
     * a [BaselineRead]. Name-not-found reads as absent
     * (inside [versionCodeNow]); any other failure
     * completes as [BaselineRead.Failed], so the deferred
     * always completes and no entry or watchdog can wedge
     * awaiting it. A null [pkgName] has no baseline to
     * read and reads as absent, as before.
     */
    private fun readBaseline(pkgName: String?): BaselineRead {
        return try {
            pkgName?.let { versionCodeNow(it) }
                ?.let { BaselineRead.Present(it) }
                ?: BaselineRead.Absent
        } catch (_: Exception) {
            BaselineRead.Failed
        }
    }

    /** [versionCodeNow] for witness reads: a failed reading proves nothing. */
    private fun versionCodeNowOrNull(pkgName: String): Long? {
        return try {
            versionCodeNow(pkgName)
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Awaits [entry]'s baseline, bounded: true only when
     * the read completed soundly (absent or present). A
     * failed read — or one still pending past
     * [InstallTierGate.BASELINE_TIMEOUT_MS], a wedged package-manager
     * read — answers false and the entry settles Error
     * without installing, so the queue can never wedge on
     * a baseline.
     */
    protected suspend fun awaitBaseline(entry: Entry): Boolean {
        val baseline = withTimeoutOrNull(InstallTierGate.BASELINE_TIMEOUT_MS) {
            entry.baselineDeferred.await()
        }
        return baseline != null && baseline !is BaselineRead.Failed
    }

    /**
     * The bulk run's content-tier gate for [entry], consulted
     * inside [processEntry] immediately before the session
     * write and again before the commit: lowering the content
     * setting while this entry is already installing must abort
     * it here, because queue cancellation cannot recall an
     * active install. Entries with no registered gate (manual
     * installs) are always permitted.
     */
    protected fun tierPermitted(entry: Entry): Boolean =
        // Entry-aware: this entry is judged by the gate
        // metadata it captured at dispatch, never by a
        // later registration's lambda for the package.
        InstallTierGate.isPermitted(entry.pkgName, entry.downloadId)

    /**
     * Proceeds to install the APK of this entry inside this method. Call [continueQueue]
     * when the install process for this entry is finished to continue the queue.
     *
     * @param entry The [Entry] of item to process
     * @see continueQueue
     */
    @CallSuper
    open fun processEntry(entry: Entry) {
        extensionManager.setInstalling(entry.downloadId)
    }

    /**
     * Called before queue continues. Override this to handle when the removed entry is
     * currently being processed.
     *
     * @return true if this entry can be removed from queue.
     */
    open fun cancelEntry(entry: Entry): Boolean {
        return true
    }

    /**
     * Called when [cancelQueue] settles an entry that had
     * already activated (its processEntry may already be
     * running past [cancelEntry]'s check): the subclass
     * tears the in-flight install down here — flag the
     * Shizuku entry cancelled, abandon the
     * PackageInstaller session — so the running
     * processEntry abandons at its next active-entry
     * re-check instead of committing a cancelled install.
     * Must be idempotent and must not block on the queue.
     */
    open fun onEntryCancelledAfterActivation(entry: Entry) {}

    /**
     * Tells the queue to continue processing the next entry and updates the install step
     * of the completed entry ([waitingInstall]) to [MangaExtensionManager].
     *
     * When [entry] is given, the settle only lands if that
     * entry is still the active one: a settle arriving after
     * the watchdog already settled the entry (and the queue
     * moved on) must never settle the next entry with the
     * stale entry's step.
     *
     * @param resultStep new install step for the processed entry.
     * @see waitingInstall
     */
    fun continueQueue(resultStep: InstallStep, entry: Entry? = null) {
        // The settle CAS runs under the queue mutex, the
        // same lock cancelQueue's find→cancel→remove→settle
        // sequence and checkQueue's activation decision
        // hold: a settle, a cancel, and an activation for
        // one entry serialize instead of interleaving, so
        // exactly one of them wins the entry.
        val completedEntry = synchronized(queue) {
            if (entry != null) {
                if (!waitingInstall.compareAndSet(entry, null)) return
                entry
            } else {
                waitingInstall.getAndSet(null) ?: return
            }
        }
        watchdogJob.getAndSet(null)?.cancel()
        extensionManager.updateInstallStep(completedEntry.downloadId, resultStep)
        checkQueue()
    }

    /**
     * Tears down [entry]'s install when its watchdog fires:
     * abandon the PackageInstaller session, or abandon the
     * Shizuku session and flag the entry so a wedged exec
     * cannot commit afterwards. Must be idempotent — the
     * entry may settle normally in the same instant.
     */
    open fun onWatchdogTimeout(entry: Entry) {}

    /**
     * Arms the settle watchdog for [entry]. At
     * [InstallTierGate.INSTALL_TIMEOUT_MS] from activation,
     * an entry that produced no result is torn down and
     * settled here: the landed witness decides Installed
     * (the package landed but its result was lost) versus
     * Error. Settling runs the queue on (or stops the
     * service, clearing the foreground notification) and
     * settles the entry's tier gate through the terminal
     * step, so a wedged entry can leak neither. Normal
     * settles cancel the watchdog in [continueQueue].
     */
    private fun startWatchdog(entry: Entry) {
        val job = tierScope.launch {
            delay(InstallTierGate.INSTALL_TIMEOUT_MS)
            if (waitingInstall.get() != entry) return@launch
            logcat(LogPriority.ERROR) {
                "Install watchdog: entry ${entry.downloadId} produced no result"
            }
            try {
                onWatchdogTimeout(entry)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logcat(LogPriority.ERROR, e) { "Watchdog teardown failed for ${entry.downloadId}" }
                CrashReporter.reportError(service, "extension-install", e)
            }
            // Version-aware witness: presence alone never
            // proves an update landed — a failed update whose
            // result was lost still has its old version
            // installed, and must settle Error, not Installed.
            // The baseline await is bounded and failure-safe:
            // a wedged or failed baseline read settles the
            // entry Error here instead of wedging the queue
            // behind a watchdog that never returns.
            val baseline = withTimeoutOrNull(InstallTierGate.BASELINE_TIMEOUT_MS) {
                entry.baselineDeferred.await()
            }
            val landed = entry.pkgName?.let { pkgName ->
                val nowVersionCode = versionCodeNowOrNull(pkgName)
                nowVersionCode != null &&
                    when (baseline) {
                        is BaselineRead.Present ->
                            nowVersionCode != baseline.versionCode

                        BaselineRead.Absent -> true

                        else -> false
                    }
            } == true
            continueQueue(if (landed) InstallStep.Installed else InstallStep.Error, entry)
        }
        watchdogJob.getAndSet(job)?.cancel()
    }

    /**
     * Settles every entry this installer owns — the active
     * one torn down first (its session abandoned, its
     * Shizuku entry flagged) so nothing can still land —
     * then stops the service. The system FGS timeout
     * ([android.app.Service.onTimeout]) and the
     * service-start watchdog both land here: the entries
     * settle Error (a package that nevertheless landed is
     * witnessed Installed by the claim settles and the
     * installed-flow reconciliation), their tier gates
     * settle through the terminal steps, and no fresh
     * entry activates under a dying service. Idempotent:
     * a second call only stops the service again.
     */
    fun settleAllAndStop() {
        if (!shuttingDown.compareAndSet(false, true)) {
            service.stopSelf()
            return
        }
        watchdogJob.getAndSet(null)?.cancel()
        // Snapshot under the queue mutex, serialized
        // against checkQueue's activation decision and
        // continueQueue's settle CAS: an entry is settled
        // here or there, never both, never neither.
        val (active, queued) = synchronized(queue) {
            val activeEntry = waitingInstall.getAndSet(null)
            val queuedEntries = queue.toList()
            queue.clear()
            activeEntry to queuedEntries
        }
        active?.let { entry ->
            try {
                onWatchdogTimeout(entry)
            } catch (e: Exception) {
                logcat(LogPriority.ERROR, e) { "Timeout teardown failed for ${entry.downloadId}" }
            }
            extensionManager.updateInstallStep(entry.downloadId, InstallStep.Error)
        }
        queued.forEach {
            extensionManager.updateInstallStep(it.downloadId, InstallStep.Error)
        }
        service.stopSelf()
    }

    /**
     * Service-start watchdog, armed in init — before any
     * Shizuku permission wait begins — so a queue that
     * never activates is bounded from service start, not
     * only from activation. The per-entry watchdog covers
     * an active entry; this covers the gap before
     * activation: entries queued behind an unanswered
     * Shizuku permission (ready stays false) would
     * otherwise hold the foreground service until the
     * system FGS timeout kills the process. Each tick, a
     * non-empty queue with no active entry is a wedge —
     * with ready true, checkQueue activates synchronously
     * on every settle and enqueue, so that state is
     * unreachable in healthy operation — and settles
     * everything and stops. An active entry means the
     * queue is progressing under its own watchdog, so the
     * loop simply re-arms.
     */
    private fun startServiceWatchdog() {
        tierScope.launch {
            while (true) {
                delay(InstallTierGate.INSTALL_TIMEOUT_MS)
                // A wedge is a queue that cannot activate:
                // entries waiting with no active entry while
                // the installer is not ready (the Shizuku
                // permission wait). With ready true,
                // checkQueue activates synchronously on
                // every enqueue and settle, so
                // queued-with-no-active is only the instant
                // between a settle and the next activation
                // — never a wedge. The re-check after a
                // short delay closes the remaining race: a
                // permission grant landing on the tick
                // activates its entry inside the window,
                // and the re-check sees it active.
                fun wedged(): Boolean = synchronized(queue) {
                    queue.isNotEmpty() && waitingInstall.get() == null && !ready
                }
                if (wedged()) {
                    delay(SERVICE_WATCHDOG_RECHECK_MS)
                    if (wedged()) {
                        logcat(LogPriority.ERROR) {
                            "Install service watchdog: queue never activated (ready=$ready)"
                        }
                        settleAllAndStop()
                        return@launch
                    }
                }
            }
        }
    }

    /**
     * Checks the queue. The provided service will be stopped if the queue is empty.
     * Will not be run when not ready.
     *
     * @see ready
     */
    fun checkQueue() {
        if (shuttingDown.get()) {
            return
        }
        if (!ready) {
            return
        }
        // The empty-check, head read, and removal are one
        // compound operation: under the queue mutex, so a
        // concurrent cancel or destroy can never interleave
        // between them and drop or double-start an entry.
        val nextEntry: Entry?
        synchronized(queue) {
            if (queue.isEmpty()) {
                service.stopSelf()
                return
            }
            val first = queue.first()
            nextEntry = if (waitingInstall.compareAndSet(null, first)) {
                queue.removeAt(0)
                first
            } else {
                null
            }
        }
        if (nextEntry != null) {
            // Activation: the watchdog arms here, so the tier
            // gate's expiry clock starts here too — an entry
            // that queued behind a wedged install (or waited
            // for Shizuku permission) keeps its gate until
            // this moment, however long the wait was.
            InstallTierGate.onInstallerEntryActivated(nextEntry.pkgName, nextEntry.downloadId)
            startWatchdog(nextEntry)
            processEntry(nextEntry)
        }
    }

    /**
     * Call this method when the provided service is destroyed.
     */
    @CallSuper
    open fun onDestroy() {
        shuttingDown.set(true)
        tierScope.cancel()
        activeInstallers.remove(this)
        // Snapshot under the queue mutex: a concurrent
        // addToQueue or cancel must not mutate the list
        // mid-iteration. Every queued entry settles with a
        // terminal step here, which also settles its tier
        // gate entry — queued gates never outlive the service.
        val queuedEntries = synchronized(queue) {
            val snapshot = queue.toList()
            queue.clear()
            snapshot
        }
        queuedEntries.forEach {
            extensionManager.updateInstallStep(it.downloadId, InstallStep.Error)
        }
        // The active entry settles with a terminal step too:
        // nulling it alone would leave its collector waiting
        // on an install that will never report again.
        waitingInstall.getAndSet(null)?.let {
            extensionManager.updateInstallStep(it.downloadId, InstallStep.Error)
        }
    }

    protected fun getActiveEntry(): Entry? = waitingInstall.get()

    /**
     * Cancels queue for the provided download ID if exists.
     *
     * @param downloadId Download ID as known by [MangaExtensionManager]
     */
    private fun cancelQueue(downloadId: Long) {
        // Only the entry the cancel names may be cancelled:
        // falling back to the active entry would cancel an
        // unrelated install whenever the named one is absent.
        // The whole find→cancel→remove→settle decision runs
        // under the queue mutex, serialized against
        // checkQueue's activation decision (which takes the
        // same lock to CAS the head entry active): either
        // the cancel removes the entry before it can
        // activate, or activation already won and the
        // cancel sees the entry active — never a torn
        // middle where cancelEntry judged the entry queued
        // while checkQueue was activating it, leaving its
        // processEntry to install a cancelled entry.
        var settledActive = false
        var settledQueued = false
        var cancelledEntry: Entry? = null
        synchronized(queue) {
            val toCancel = queue.find { it.downloadId == downloadId }
                ?: waitingInstall.get()?.takeIf { it.downloadId == downloadId }
                ?: return
            if (!cancelEntry(toCancel)) return
            cancelledEntry = toCancel
            queue.remove(toCancel)
            if (waitingInstall.compareAndSet(toCancel, null)) {
                // The entry had activated: its processEntry
                // may already be running, so flag/abandon
                // it now — its active-entry re-checks (and
                // the cancelled flag) stop the commit.
                settledActive = true
                onEntryCancelledAfterActivation(toCancel)
            } else if (waitingInstall.get() != toCancel) {
                // Never activated (or already settled by
                // continueQueue, which CASes under this same
                // lock): a queued entry settles Idle here; an
                // entry continueQueue already settled keeps
                // its real step, so Idle is emitted only
                // when this cancel removed it from the queue.
                settledQueued = true
            }
        }
        if (settledActive) {
            watchdogJob.getAndSet(null)?.cancel()
            checkQueue()
            extensionManager.updateInstallStep(downloadId, InstallStep.Idle)
        } else if (settledQueued && cancelledEntry != null) {
            extensionManager.updateInstallStep(downloadId, InstallStep.Idle)
        }
    }

    /**
     * Install item to queue.
     *
     * @param downloadId Download ID as known by [MangaExtensionManager]
     * @param uri Uri of APK to install
     */
    data class Entry(
        val downloadId: Long,
        val uri: Uri,
        val pkgName: String? = null,

        /**
         * Version code at queue time, for the watchdog's
         * landed witness, read on IO at queue time (see
         * [addToQueue]). processEntry awaits it before any
         * step that could land the package.
         */
        val baselineDeferred: CompletableDeferred<BaselineRead> =
            CompletableDeferred<BaselineRead>().apply { complete(BaselineRead.Absent) },
    )

    init {
        // Registered for cancel delivery from construction,
        // like the broadcast receiver this replaces: delivery
        // is posted to the main thread, so a cancel can only
        // run after construction (and subclass init) finished.
        activeInstallers.add(this)
        // Armed at construction — service start — so the
        // Shizuku permission wait that begins in the
        // subclass init below is already bounded.
        startServiceWatchdog()
    }

    /**
     * Starts the content-tier watch once, from the first
     * [addToQueue]. Watch the content tier while an entry
     * is active: the gate checks inside processEntry cover
     * the moments before the write and before the commit,
     * but a lowering after the commit (PackageInstaller)
     * or during a long session write (Shizuku) must still
     * stop the entry. cancelEntry abandons the session
     * (PackageInstaller) or flags the entry so its
     * pre-commit check aborts (Shizuku). Once the system
     * reports the package landed, nothing can recall it;
     * that landed remainder is the only unguarded window.
     */
    private fun startTierCollectorOnce() {
        if (!tierCollectorStarted.compareAndSet(false, true)) return
        tierScope.launch {
            sourcePreferences.mangaContentTierChanges().collect {
                val active = waitingInstall.get() ?: return@collect
                if (!tierPermitted(active)) {
                    cancelEntry(active)
                }
            }
        }
    }

    companion object {
        /** Re-check gap before the service watchdog settles a wedged queue. */
        private const val SERVICE_WATCHDOG_RECHECK_MS = 1000L

        /**
         * Installers currently alive, registered in init and
         * removed in onDestroy. Cancel requests are delivered
         * to every registered installer (each ignores IDs it
         * does not own), preserving the in-process broadcast
         * this replaced: asynchronous, main-thread, in order,
         * and dropped when no installer is alive or the
         * installer was destroyed before delivery.
         */
        private val activeInstallers = Collections.synchronizedSet(mutableSetOf<InstallerManga>())

        private val mainHandler = Handler(Looper.getMainLooper())

        /**
         * Attempts to cancel the installation entry for the provided download ID.
         *
         * @param context kept for call-site compatibility; delivery is
         * in-process and needs no context.
         * @param downloadId Download ID as known by [MangaExtensionManager]
         */
        fun cancelInstallQueue(context: Context, downloadId: Long) {
            if (downloadId < 0) return
            mainHandler.post {
                val installers = synchronized(activeInstallers) { activeInstallers.toList() }
                installers.forEach { it.cancelQueue(downloadId) }
            }
        }
    }
}

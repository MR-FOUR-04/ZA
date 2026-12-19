package eu.kanade.tachiyomi.extension.manga.installer

import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageInstaller
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.core.content.IntentSanitizer
import eu.kanade.tachiyomi.extension.InstallStep
import eu.kanade.tachiyomi.extension.LivePackageInstallerSessions
import eu.kanade.tachiyomi.util.system.getParcelableExtraCompat
import eu.kanade.tachiyomi.util.system.getUriSize
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import logcat.LogPriority
import tachiyomi.core.common.util.system.logcat
import java.util.concurrent.atomic.AtomicReference

class PackageInstallerInstallerManga(private val service: Service) : InstallerManga(service) {

    private val packageInstaller = service.packageManager.packageInstaller

    // Session work runs here, never on the service's main
    // thread: the copy into the session is blocking IO, and
    // on the main thread it would starve the main-thread
    // cancel broadcast for the whole copy — a cancel (or the
    // tier observer's abandon) could only land after the
    // commit. On IO the broadcast delivers mid-copy and the
    // body's active-entry re-checks abandon the session
    // uncommitted. The session/CAS discipline is unchanged:
    // the captured (entry, session) pair, the atomic slot,
    // and continueQueue's queue-locked CAS are all
    // thread-safe already.
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val packageActionReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            // Capture the (entry, session) pair once: every
            // read and clear below uses this snapshot, and a
            // clear only lands if the pair is still current —
            // a stale broadcast or watchdog must never null
            // or abandon the next entry's session.
            val session = activeSession.get() ?: return
            // Only the active session's own result may settle
            // the active entry: a stale broadcast (or another
            // installer's, before the actions were split)
            // must never settle an unrelated install.
            val sessionId = intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1)
            if (sessionId != session.second) return
            // Entry-aware settles: if the watchdog already
            // settled this entry, these settles are no-ops
            // instead of settling the next entry.
            val entry = session.first
            when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
                PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                    // Guarded end to end: a null action, a sanitizer
                    // failure, or a missing installer activity settles
                    // the entry Error instead of crashing onReceive.
                    val userAction = try {
                        intent.getParcelableExtraCompat<Intent>(Intent.EXTRA_INTENT)
                            ?.let { rawAction ->
                                val action = rawAction.action ?: return@let null
                                // Doesn't actually needed as the receiver is actually not exported
                                // But the warnings can't be suppressed without this
                                IntentSanitizer.Builder()
                                    .allowAction(action)
                                    .allowExtra(PackageInstaller.EXTRA_SESSION_ID) { id -> id == session.second }
                                    .allowAnyComponent()
                                    .allowPackage {
                                        // There is no way to check the actual installer name so allow all.
                                        true
                                    }
                                    .build()
                                    .sanitizeByFiltering(rawAction)
                            }
                    } catch (e: Exception) {
                        logcat(LogPriority.ERROR, e) { "Failed to prepare install prompt for $intent" }
                        null
                    }
                    if (userAction == null) {
                        logcat(LogPriority.ERROR) { "Fatal error for $intent" }
                        abandonSessionQuietly(session.second)
                        activeSession.compareAndSet(session, null)
                        continueQueue(InstallStep.Error, entry)
                        return
                    }
                    // A cancel (or the watchdog) may have
                    // settled this entry while its commit was
                    // in flight: never launch the prompt for
                    // an entry that is no longer active.
                    if (getActiveEntry() != entry) {
                        abandonSessionQuietly(session.second)
                        activeSession.compareAndSet(session, null)
                        return
                    }
                    // Tier gate before the system prompt is
                    // launched: once the prompt is on screen it
                    // cannot be recalled, so a lowering that
                    // landed while the session committed is
                    // honoured here by abandoning the session
                    // instead of asking the user to install.
                    if (!tierPermitted(entry)) {
                        abandonSessionQuietly(session.second)
                        activeSession.compareAndSet(session, null)
                        continueQueue(InstallStep.Idle, entry)
                        return
                    }
                    userAction.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    try {
                        service.startActivity(userAction)
                    } catch (e: Exception) {
                        logcat(LogPriority.ERROR, e) { "Failed to launch install prompt" }
                        abandonSessionQuietly(session.second)
                        activeSession.compareAndSet(session, null)
                        continueQueue(InstallStep.Error, entry)
                        return
                    }
                }

                PackageInstaller.STATUS_FAILURE_ABORTED -> {
                    activeSession.compareAndSet(session, null)
                    LivePackageInstallerSessions.unregister(session.second)
                    continueQueue(InstallStep.Idle, entry)
                }

                PackageInstaller.STATUS_SUCCESS -> {
                    // Landed: from here the package cannot be
                    // recalled, which is the one window the
                    // tier observer cannot close.
                    activeSession.compareAndSet(session, null)
                    LivePackageInstallerSessions.unregister(session.second)
                    continueQueue(InstallStep.Installed, entry)
                }

                else -> {
                    activeSession.compareAndSet(session, null)
                    LivePackageInstallerSessions.unregister(session.second)
                    continueQueue(InstallStep.Error, entry)
                }
            }
        }
    }

    // The active entry's session as one atomic pair: the
    // receiver (main thread), processEntry (IO),
    // the watchdog and the tier observer (IO) all touch it,
    // and a plain var lets a stale reader null or abandon
    // the next entry's session.
    private val activeSession = AtomicReference<Pair<Entry, Int>?>(null)

    // Always ready
    override var ready = true

    override fun processEntry(entry: Entry) {
        scope.launch { processEntryIo(entry) }
    }

    private suspend fun processEntryIo(entry: Entry) {
        // Active-entry re-check first: a cancel may have
        // settled this entry after checkQueue activated it
        // but before this call — its terminal step is
        // already emitted, so create no session and settle
        // nothing again.
        if (getActiveEntry() != entry) {
            return
        }
        super.processEntry(entry)
        // The watchdog baseline is read on IO at queue
        // time; await it before any step that could land
        // the package, keeping it strictly pre-install. A
        // failed or wedged read settles Error without
        // installing, so the queue never wedges on it.
        if (!awaitBaseline(entry)) {
            continueQueue(InstallStep.Error, entry)
            return
        }
        // The watchdog may have settled this entry while
        // the baseline read ran: create no session for an
        // entry that is no longer active.
        if (getActiveEntry() != entry) {
            return
        }
        // Tier gate before any session exists: the gate
        // inside the install itself is what stops a
        // mid-run tier lowering from landing the package,
        // re-checked before the write and before the
        // commit below.
        if (!tierPermitted(entry)) {
            continueQueue(InstallStep.Idle, entry)
            return
        }
        // One retry for a vanished session (see the
        // catch below): the attempt counter bounds the
        // loop, every other path returns.
        var attempt = 0
        while (true) {
            attempt++
            var tierAborted = false
            var abandonedInactive = false
            // This entry's own session pair, captured once and
            // used for every read, abandon, and clear below: the
            // shared slot may already hold the next entry's
            // session by the time a late path here runs.
            var entrySession: Pair<Entry, Int>? = null
            try {
                val installParams = PackageInstaller.SessionParams(
                    PackageInstaller.SessionParams.MODE_FULL_INSTALL,
                )
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    installParams.setRequireUserAction(
                        PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED,
                    )
                }
                // Re-check immediately before the session is
                // created: a cancel that settled this entry
                // since the entry check must not leave a live
                // session behind it.
                if (getActiveEntry() != entry) {
                    return
                }
                entrySession = entry to packageInstaller.createSession(installParams)
                val ownSession = entrySession
                // Registered before the slot publishes it, so a
                // service-start orphan sweep on either side can
                // never mistake this live session for an orphan.
                LivePackageInstallerSessions.register(ownSession.second)
                activeSession.set(ownSession)
                val fileSize = service.getUriSize(entry.uri) ?: throw IllegalStateException()
                installParams.setSize(fileSize)

                // Before the session write: a cancel that
                // settled this entry since the session was
                // created abandons it here, uncommitted and
                // without re-settling.
                if (getActiveEntry() != entry) {
                    abandonSessionQuietly(ownSession.second)
                    activeSession.compareAndSet(ownSession, null)
                    return
                }
                // Tier gate before the session write: a lowering
                // since the check above aborts before the APK is
                // copied into the session.
                if (!tierPermitted(entry)) {
                    abandonSessionQuietly(ownSession.second)
                    activeSession.compareAndSet(ownSession, null)
                    continueQueue(InstallStep.Idle, entry)
                    return
                }
                val session = packageInstaller.openSession(ownSession.second)
                session.use {
                    val inputStream = service.contentResolver.openInputStream(entry.uri)
                        ?: throw IllegalStateException()
                    inputStream.use { input ->
                        val outputStream = session.openWrite(entry.downloadId.toString(), 0, fileSize)
                        outputStream.use { output ->
                            input.copyTo(output)
                            session.fsync(output)
                        }
                    }

                    // Immediately before the commit — the step
                    // that actually lands the package — the entry
                    // must still be the active one: a cancel that
                    // settled it during the copy abandons the
                    // session below, uncommitted.
                    if (getActiveEntry() != entry) {
                        abandonedInactive = true
                    } else if (!tierPermitted(entry)) {
                        // Tier gate immediately before the commit.
                        // A lowering during the copy aborts here:
                        // the session is abandoned below,
                        // uncommitted, so nothing lands and the
                        // bulk run counts the package skipped by
                        // the setting.
                        tierAborted = true
                    } else {
                        val intentSender = PendingIntent.getBroadcast(
                            service,
                            ownSession.second,
                            Intent(INSTALL_ACTION).setPackage(service.packageName),
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0,
                        ).intentSender
                        session.commit(intentSender)
                    }
                }
                if (abandonedInactive) {
                    // Already settled by the cancel: abandon
                    // the session and emit nothing again.
                    abandonSessionQuietly(ownSession.second)
                    activeSession.compareAndSet(ownSession, null)
                    return
                }
                if (tierAborted) {
                    abandonSessionQuietly(ownSession.second)
                    activeSession.compareAndSet(ownSession, null)
                    continueQueue(InstallStep.Idle, entry)
                }
                // Committed (or tier-aborted above): the
                // result broadcast settles a committed
                // entry; nothing retries past this point.
                return
            } catch (e: Exception) {
                // A session that vanished under us — swept
                // as an orphan in the create-to-register
                // window before this attempt could claim
                // it — fails open/write/commit with the
                // session gone. That is not this entry's
                // failure: while the entry is still active
                // and tier-permitted, recreate the session,
                // re-register it, and redo the copy once.
                // Any other failure (session still there,
                // entry settled, tier lowered) settles as
                // before, and the retry never repeats.
                val vanishedSession = entrySession?.takeIf { ownSession ->
                    try {
                        packageInstaller.getSessionInfo(ownSession.second) == null
                    } catch (_: Exception) {
                        false
                    }
                }
                if (attempt == 1 &&
                    vanishedSession != null &&
                    getActiveEntry() == entry &&
                    tierPermitted(entry)
                ) {
                    logcat(LogPriority.WARN, e) {
                        "Session ${vanishedSession.second} vanished for ${entry.downloadId}; recreating once"
                    }
                    // The session is already gone: unregister
                    // it (no abandon to attempt) and detach
                    // its pair before the next attempt
                    // publishes the recreated session.
                    LivePackageInstallerSessions.unregister(vanishedSession.second)
                    activeSession.compareAndSet(vanishedSession, null)
                    continue
                }
                logcat(LogPriority.ERROR, e) { "Failed to install extension ${entry.downloadId} ${entry.uri}" }
                entrySession?.let { ownSession ->
                    abandonSessionQuietly(ownSession.second)
                    activeSession.compareAndSet(ownSession, null)
                }
                // The tier observer may have abandoned this
                // session mid-copy, which surfaces here as a
                // failed commit: that is a tier abort (Idle),
                // not an install failure.
                continueQueue(
                    if (tierPermitted(entry)) InstallStep.Error else InstallStep.Idle,
                    entry,
                )
                return
            }
        }
    }

    override fun onWatchdogTimeout(entry: Entry) {
        // The result broadcast never arrived: abandon the
        // session so nothing can still land, and detach it
        // first so a late broadcast is ignored as stale. The
        // base watchdog then settles the entry (Installed if
        // the package landed despite the lost result). The
        // detach compares the captured pair, so a watchdog
        // racing the next entry's start can never detach or
        // abandon the next entry's session.
        val session = activeSession.get() ?: return
        if (session.first != entry) return
        if (activeSession.compareAndSet(session, null)) {
            abandonSessionQuietly(session.second)
        }
    }

    // cancelQueue settled an entry that had activated:
    // abandon its session too, so a processEntry already
    // past its entry re-check cannot commit it.
    override fun onEntryCancelledAfterActivation(entry: Entry) {
        val session = activeSession.get() ?: return
        if (session.first != entry) return
        if (activeSession.compareAndSet(session, null)) {
            abandonSessionQuietly(session.second)
        }
    }

    override fun cancelEntry(entry: Entry): Boolean {
        val session = activeSession.get()
        if (session != null && session.first == entry) {
            // Abandoning settles the entry through the
            // STATUS_FAILURE_ABORTED broadcast; returning
            // false keeps the queue from settling it here.
            // The tier observer in the base class calls
            // this for a post-commit lowering too, so the
            // session is abandoned any time before it lands.
            abandonSessionQuietly(session.second)
            return false
        }
        return true
    }

    private fun abandonSessionQuietly(sessionId: Int) {
        // The session is dead or landing either way once
        // abandon is attempted; it must not stay registered
        // and shield a later orphan from cleanup.
        LivePackageInstallerSessions.unregister(sessionId)
        try {
            packageInstaller.abandonSession(sessionId)
        } catch (e: Exception) {
            // Already landed or already abandoned: there is
            // nothing left to recall.
            logcat(LogPriority.ERROR, e) { "Failed to abandon session $sessionId" }
        }
    }

    override fun onDestroy() {
        service.unregisterReceiver(packageActionReceiver)
        // The service is going away with its entry settled
        // Error by the base destroy: abandon the active
        // session so a committed-but-unanswered session
        // cannot land after the UI already said Error, and
        // unregister it so the next service start's orphan
        // sweep sees the truth. A body still copying
        // re-checks its entry inactive and abandons again,
        // harmlessly.
        activeSession.getAndSet(null)?.let { abandonSessionQuietly(it.second) }
        // The base settles the active entry; a body still
        // copying on IO sees it inactive at its next
        // re-check and abandons its session uncommitted.
        scope.cancel()
        super.onDestroy()
    }

    init {
        ContextCompat.registerReceiver(
            service,
            packageActionReceiver,
            IntentFilter(INSTALL_ACTION),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
    }
}

// Distinct per side: a shared action let one side's result
// broadcast settle the other side's active entry.
private const val INSTALL_ACTION = "PackageInstallerInstallerManga.INSTALL_ACTION"

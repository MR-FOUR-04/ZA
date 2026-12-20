package eu.kanade.tachiyomi.extension.anime.installer

import android.app.Service
import android.content.pm.PackageManager
import android.os.Process
import eu.kanade.tachiyomi.extension.InstallStep
import eu.kanade.tachiyomi.util.system.getUriSize
import eu.kanade.tachiyomi.util.system.toast
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import logcat.LogPriority
import rikka.shizuku.Shizuku
import rikka.shizuku.ShizukuRemoteProcess
import tachiyomi.core.common.util.system.logcat
import tachiyomi.i18n.MR
import tachiyomi.i18n.ext_installer_shizuku_stopped
import java.io.BufferedReader
import java.io.InputStream
import java.util.Collections

class ShizukuInstallerAnime(private val service: Service) : InstallerAnime(service) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    // Active entries the user (or a tier lowering) cancelled:
    // the shell session cannot be recalled mid-exec, so the
    // entry checks this flag after each exec and abandons
    // its session before the commit instead of landing.
    private val cancelledDownloads = Collections.synchronizedSet(mutableSetOf<Long>())

    // The active entry's shell session, for the watchdog:
    // processEntry's session id is a coroutine local, so the
    // watchdog needs it here to abandon a wedged session.
    // Keyed by entry identity: a stale entry's late create
    // return or finally must never overwrite or clear the
    // next entry's session.
    @Volatile
    private var activeSession: Pair<Entry, String>? = null

    private val shizukuDeadListener = Shizuku.OnBinderDeadListener {
        logcat(LogPriority.ERROR) { "Shizuku was killed prematurely" }
        service.stopSelf()
    }

    private val shizukuPermissionListener = object : Shizuku.OnRequestPermissionResultListener {
        override fun onRequestPermissionResult(requestCode: Int, grantResult: Int) {
            if (requestCode == SHIZUKU_PERMISSION_REQUEST_CODE) {
                if (grantResult == PackageManager.PERMISSION_GRANTED) {
                    ready = true
                    checkQueue()
                } else {
                    service.stopSelf()
                }
                Shizuku.removeRequestPermissionResultListener(this)
            }
        }
    }

    override var ready = false

    override fun processEntry(entry: Entry) {
        super.processEntry(entry)
        scope.launch {
            var sessionId: String? = null
            try {
                // Active-entry re-check first: a cancel (or
                // the watchdog) may have settled this entry
                // after checkQueue activated it but before
                // this coroutine ran — its terminal step is
                // already emitted, so install nothing and
                // settle nothing again.
                if (getActiveEntry() != entry) {
                    return@launch
                }
                // The watchdog baseline is read on IO at
                // queue time; await it before any step
                // that could land the package, keeping it
                // strictly pre-install. A failed or wedged
                // read settles Error without installing, so
                // the queue never wedges on it.
                if (!awaitBaseline(entry)) {
                    continueQueue(InstallStep.Error, entry)
                    return@launch
                }
                // The watchdog may have settled this entry
                // while the baseline read ran: install
                // nothing for an entry no longer active.
                if (getActiveEntry() != entry) {
                    return@launch
                }
                // Tier gate before any session exists: a lowering
                // that landed while this entry waited (or while
                // its download ran) aborts it before a byte is
                // written, since queue cancellation cannot stop
                // an active Shizuku install.
                if (!tierPermitted(entry) || entry.downloadId in cancelledDownloads) {
                    continueQueue(InstallStep.Idle, entry)
                    return@launch
                }
                val size = service.getUriSize(entry.uri) ?: throw IllegalStateException()
                service.contentResolver.openInputStream(entry.uri)!!.use {
                    val userId = Process.myUserHandle().hashCode()
                    val createCommand = "pm install-create --user $userId -r -i ${service.packageName} -S $size"
                    val createResult = exec(createCommand)
                    // exec blocks in waitFor, which coroutine
                    // cancellation cannot interrupt: re-check
                    // after each exec so a destroyed service
                    // abandons its session instead of committing.
                    ensureActive()
                    sessionId = SESSION_ID_REGEX.find(createResult.out)?.value
                        ?: throw RuntimeException("Failed to create install session")
                    // Publish the session only while this entry
                    // is still the active one: a create exec
                    // that wedged past the watchdog returns
                    // after the entry settled and the next entry
                    // started, and must not overwrite its
                    // session. The cancelled flag (set by the
                    // watchdog before it looks for a session)
                    // abandons this session here, before any
                    // write or commit can land it.
                    if (getActiveEntry() == entry) {
                        activeSession = entry to sessionId
                    }
                    // Before the write: a cancel that settled
                    // this entry during the create exec
                    // abandons the fresh session here — the
                    // entry is already settled, so nothing is
                    // emitted again.
                    if (getActiveEntry() != entry) {
                        abandonSessionQuietly(sessionId)
                        return@launch
                    }
                    if (!tierPermitted(entry) || entry.downloadId in cancelledDownloads) {
                        abandonSessionQuietly(sessionId)
                        continueQueue(InstallStep.Idle, entry)
                        return@launch
                    }

                    val writeResult = exec("pm install-write -S $size $sessionId base -", it)
                    ensureActive()
                    if (writeResult.resultCode != 0) {
                        throw RuntimeException("Failed to write APK to session $sessionId")
                    }

                    // Immediately before the commit — the step
                    // that actually lands the package — the
                    // entry must still be the active one: a
                    // cancel that settled it during the write
                    // abandons the session here without
                    // committing (and without re-settling).
                    if (getActiveEntry() != entry) {
                        abandonSessionQuietly(sessionId)
                        return@launch
                    }
                    // Tier gate again immediately before the
                    // commit. A lowering (or a cancel) during
                    // the session write aborts here: abandon
                    // the session so nothing lands, and settle
                    // as Idle so the bulk run counts it skipped
                    // by the setting or stopped, never failed.
                    if (!tierPermitted(entry) || entry.downloadId in cancelledDownloads) {
                        abandonSessionQuietly(sessionId)
                        continueQueue(InstallStep.Idle, entry)
                        return@launch
                    }

                    val commitResult = exec("pm install-commit $sessionId")
                    if (commitResult.resultCode != 0) {
                        throw RuntimeException("Failed to commit install session $sessionId")
                    }

                    continueQueue(InstallStep.Installed, entry)
                }
            } catch (e: CancellationException) {
                // The service is being destroyed: abandon the
                // session so nothing lands, settle the entry,
                // then let the cancellation propagate.
                sessionId?.let { abandonSessionQuietly(it) }
                continueQueue(InstallStep.Error, entry)
                throw e
            } catch (e: Exception) {
                logcat(LogPriority.ERROR, e) { "Failed to install extension ${entry.downloadId} ${entry.uri}" }
                sessionId?.let { abandonSessionQuietly(it) }
                continueQueue(InstallStep.Error, entry)
            } finally {
                cancelledDownloads.remove(entry.downloadId)
                // Clear only this entry's own session: a stale
                // entry finishing late must not null the next
                // entry's session and blind its watchdog.
                if (activeSession?.first == entry) {
                    activeSession = null
                }
            }
        }
    }

    override fun onWatchdogTimeout(entry: Entry) {
        // No result within the install bound: flag the entry
        // FIRST, before looking for a session — a wedged
        // create exec has no session yet, and its late
        // return must still see the flag and abandon instead
        // of committing after the Error settle. Then abandon
        // this entry's own session if one exists. The base
        // watchdog then settles the entry (Installed if the
        // commit landed despite the wedge); the entry
        // coroutine's own later settle is entry-aware and
        // no-ops.
        cancelledDownloads += entry.downloadId
        val session = activeSession ?: return
        if (session.first != entry) return
        abandonSessionQuietly(session.second)
    }

    // An active entry cannot be cancelled through the queue —
    // its shell session is already running — so cancelling it
    // flags it here and processEntry abandons the session at
    // its next post-exec check, before the commit. Queued
    // entries cancel immediately through the queue.
    override fun cancelEntry(entry: Entry): Boolean {
        if (getActiveEntry() == entry) {
            cancelledDownloads += entry.downloadId
            return false
        }
        return true
    }

    // cancelQueue settled an entry that had activated:
    // flag it too, so a processEntry already past its
    // entry re-check still abandons at its pre-write /
    // pre-commit checks instead of committing.
    override fun onEntryCancelledAfterActivation(entry: Entry) {
        cancelledDownloads += entry.downloadId
    }

    override fun onDestroy() {
        Shizuku.removeBinderDeadListener(shizukuDeadListener)
        Shizuku.removeRequestPermissionResultListener(shizukuPermissionListener)
        scope.cancel()
        super.onDestroy()
    }

    /**
     * Abandons [sessionId] without ever throwing: abandon
     * runs inside catch arms and the watchdog, where a
     * Shizuku binder that died mid-install makes exec()
     * itself throw — and a throw there escapes the catch
     * and kills the process instead of settling the entry
     * Error. A failed abandon leaves a shell session the
     * system reaps on its own; the entry still settles.
     */
    private fun abandonSessionQuietly(sessionId: String) {
        try {
            exec("pm install-abandon $sessionId")
        } catch (e: Exception) {
            logcat(LogPriority.ERROR, e) { "Failed to abandon Shizuku session $sessionId" }
        }
    }

    private fun exec(command: String, stdin: InputStream? = null): ShellResult {
        // Shizuku 13.1.5 made newProcess private; invoke it reflectively.
        val process = Shizuku::class.java
            .getDeclaredMethod(
                "newProcess",
                Array<String>::class.java,
                Array<String>::class.java,
                String::class.java,
            )
            .apply { isAccessible = true }
            .invoke(null, arrayOf("sh", "-c", command), null, null) as ShizukuRemoteProcess
        if (stdin != null) {
            process.outputStream.use { stdin.copyTo(it) }
        }
        val output = process.inputStream.bufferedReader().use(BufferedReader::readText)
        val resultCode = process.waitFor()
        return ShellResult(resultCode, output)
    }

    private data class ShellResult(val resultCode: Int, val out: String)

    init {
        // pingBinder → checkSelfPermission is a race: the
        // binder can die between the two calls, and every
        // Shizuku call here throws when it does. Any throw
        // settles this installer not-ready and stops the
        // service (whose destroy settles the queued
        // entries) instead of crashing out of the service
        // start that constructed it.
        ready = try {
            Shizuku.addBinderDeadListener(shizukuDeadListener)
            if (Shizuku.pingBinder()) {
                if (Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED) {
                    true
                } else {
                    Shizuku.addRequestPermissionResultListener(shizukuPermissionListener)
                    Shizuku.requestPermission(SHIZUKU_PERMISSION_REQUEST_CODE)
                    false
                }
            } else {
                logcat(LogPriority.ERROR) { "Shizuku is not ready to use" }
                service.toast(MR.strings.ext_installer_shizuku_stopped)
                service.stopSelf()
                false
            }
        } catch (e: Exception) {
            logcat(LogPriority.ERROR, e) { "Shizuku init failed" }
            service.stopSelf()
            false
        }
    }
}

private const val SHIZUKU_PERMISSION_REQUEST_CODE = 14045
private val SESSION_ID_REGEX = Regex("(?<=\\[).+?(?=])")

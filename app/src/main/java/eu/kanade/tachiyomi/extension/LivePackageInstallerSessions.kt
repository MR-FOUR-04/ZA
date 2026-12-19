package eu.kanade.tachiyomi.extension

import android.content.pm.PackageInstaller
import logcat.LogPriority
import tachiyomi.core.common.util.system.logcat
import java.util.concurrent.ConcurrentHashMap

/**
 * Registry of the PackageInstaller sessions this process's
 * install services currently own, across both sides (manga
 * and anime share one [PackageInstaller], so a per-side
 * view cannot tell a live session from an orphan).
 *
 * A session is registered when an installer creates it and
 * unregistered when it is abandoned or reaches a terminal
 * result. On install-service start, every session the
 * system still lists for this app ([PackageInstaller.mySessions])
 * that is not registered here is an orphan — its owning
 * process or service died between create and commit — and
 * is abandoned so its staged APK cannot leak (or land
 * later, unaccounted) forever. After a process death the
 * registry is empty, so every listed session is orphaned
 * by construction; within one process lifetime, the other
 * side's live session stays registered and is never
 * touched.
 */
object LivePackageInstallerSessions {

    private val liveSessionIds = ConcurrentHashMap.newKeySet<Int>()

    fun register(sessionId: Int) {
        liveSessionIds += sessionId
    }

    fun unregister(sessionId: Int) {
        liveSessionIds -= sessionId
    }

    /**
     * Abandons every system-listed session this process does
     * not own. Best-effort: a session that landed or was
     * already abandoned in the meantime refuses the abandon,
     * which is exactly the nothing-left-to-recall case.
     */
    fun abandonOrphans(packageInstaller: PackageInstaller) {
        val sessions = try {
            packageInstaller.mySessions
        } catch (e: Exception) {
            logcat(LogPriority.ERROR, e) { "Failed to list install sessions for orphan cleanup" }
            return
        }
        sessions.forEach { info ->
            if (info.sessionId !in liveSessionIds) {
                try {
                    packageInstaller.abandonSession(info.sessionId)
                } catch (e: Exception) {
                    logcat(LogPriority.ERROR, e) {
                        "Failed to abandon orphaned install session ${info.sessionId}"
                    }
                }
            }
        }
    }
}

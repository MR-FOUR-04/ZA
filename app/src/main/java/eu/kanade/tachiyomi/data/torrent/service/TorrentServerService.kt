package eu.kanade.tachiyomi.data.torrent.service

import android.app.Application
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import aniyomi.core.common.torrent.ProxyMode
import aniyomi.core.common.torrent.TorrentPreferences
import aniyomi.core.common.torrent.TorrentServerApi
import aniyomi.core.common.torrent.TorrentServerUtils
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.data.notification.Notifications
import eu.kanade.tachiyomi.network.NetworkPreferences
import eu.kanade.tachiyomi.util.system.cancelNotification
import eu.kanade.tachiyomi.util.system.notificationBuilder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import logcat.LogPriority
import tachiyomi.core.common.i18n.stringResource
import tachiyomi.core.common.util.system.logcat
import tachiyomi.i18n.MR
import tachiyomi.i18n.aniyomi.AYMR
import tachiyomi.i18n.aniyomi.torrentserver_is_running
import tachiyomi.i18n.app_name
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import xyz.secozzi.torrserver.TorrServer
import kotlin.time.Duration.Companion.seconds

class TorrentServerService : Service() {
    // SupervisorJob so cancel() actually cancels in-flight work:
    // a scope over an empty context has no Job to cancel, and the
    // async start below could then complete after the service was
    // stopped, leaving the native server running with no FGS.
    // Recreated on ACTION_START if a previous stop cancelled it
    // (a launch on a cancelled scope silently no-ops).
    private var serviceScope = CoroutineScope(SupervisorJob())

    // Set by every stop path before the native stop, and cleared
    // only by ACTION_START. The start coroutine checks it after
    // each blocking/suspending step: the native start call does
    // not cooperate with cancellation, so a start that returns
    // after a stop must undo itself instead of marking the
    // server running.
    @Volatile
    private var stopped = true
    private val applicationContext = Injekt.get<Application>()
    private val networkPreferences = Injekt.get<NetworkPreferences>()
    private val torrentPreferences = Injekt.get<TorrentPreferences>()
    private val torrentServerUtils = Injekt.get<TorrentServerUtils>()
    private val api = Injekt.get<TorrentServerApi>()

    override fun onBind(p0: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        intent?.let {
            if (it.action != null) {
                when (it.action) {
                    ACTION_START -> {
                        stopped = false
                        if (!serviceScope.isActive) {
                            serviceScope = CoroutineScope(SupervisorJob())
                        }
                        startServer()
                        notification(applicationContext)
                        return START_STICKY
                    }

                    ACTION_STOP -> {
                        stopServer()
                        return START_NOT_STICKY
                    }
                }
            }
        }
        return START_NOT_STICKY
    }

    private fun startServer() {
        serviceScope.launch {
            if (stopped) return@launch
            if (api.echo() == "") {
                // A stop can land while echo() is in flight (the
                // foreground-fail path below runs synchronously
                // after this launch). Never start the native
                // server for a service that is already stopping.
                if (stopped) return@launch
                if (networkPreferences.verboseLogging().get()) {
                    TorrServer.registerLogCallback()
                }

                val proxyMode = torrentPreferences.torrServerProxyMode().get()
                val port = TorrServer.startServer(
                    port = torrentPreferences.torrServerPort().get(),
                    path = filesDir.absolutePath,
                    proxyMode = proxyMode.value,
                    proxyUrl = if (proxyMode == ProxyMode.None) "" else torrentPreferences.torrServerProxyUrl().get(),
                )
                // The native start blocks and ignores cancellation:
                // if a stop raced it, the stop's own stopServer()
                // may have run before the native start finished,
                // so undo the start here instead of marking the
                // server running without a foreground service.
                if (stopped) {
                    TorrServer.stopServer()
                    return@launch
                }
                if (port != -1) {
                    api.setPort(port)
                    wait(10)
                    if (stopped) {
                        TorrServer.stopServer()
                        return@launch
                    }
                    torrentServerUtils.setTrackersList()
                }
            }
        }
    }

    private fun stopServer() {
        // Mark stopped synchronously, before the async native
        // stop: an in-flight start must see the stop even if it
        // returns from the native call before this launch runs.
        // The scope is cancelled in onDestroy, which stopSelf()
        // below triggers; onDestroy also stops the native server
        // again, so the native stop happens on every path.
        stopped = true
        serviceScope.launch {
            TorrServer.stopServer()
            applicationContext.cancelNotification(Notifications.ID_TORRENT_SERVER)
            stopSelf()
        }
    }

    // API 34 timeout callback. dataSync services get a cumulative
    // 6h/24h budget on API 35+; without this the system kills the
    // process (RemoteServiceException) with the native server still
    // running. Stop the server and the service cleanly instead.
    override fun onTimeout(startId: Int) {
        handleTimeout()
    }

    // API 35+ timeout callback (dataSync budget): same clean stop.
    override fun onTimeout(startId: Int, fgsType: Int) {
        handleTimeout()
    }

    private fun handleTimeout() {
        logcat(LogPriority.ERROR) { "Torrent server service timed out by the system; stopping" }
        // Cancel first: an in-flight start suspended in echo() or
        // wait() dies here, and one blocked in the native start
        // sees stopped on return and undoes itself.
        stopped = true
        serviceScope.cancel()
        TorrServer.stopServer()
        applicationContext.cancelNotification(Notifications.ID_TORRENT_SERVER)
        stopSelf()
    }

    override fun onDestroy() {
        stopped = true
        serviceScope.cancel()
        TorrServer.stopServer()
        super.onDestroy()
    }

    private fun notification(context: Context) {
        // fuck android 14
        val startAgainIntent = PendingIntent.getService(
            applicationContext,
            0,
            Intent(applicationContext, TorrentServerService::class.java).apply {
                action = ACTION_START
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val exitPendingIntent =
            PendingIntent.getService(
                applicationContext,
                0,
                Intent(applicationContext, TorrentServerService::class.java).apply {
                    action = ACTION_STOP
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )

        val builder = context.notificationBuilder(Notifications.CHANNEL_TORRENT_SERVER) {
            setSmallIcon(R.drawable.ic_ani)
            setContentText(stringResource(AYMR.strings.torrentserver_is_running))
            setContentTitle(stringResource(MR.strings.app_name))
            setAutoCancel(false)
            setOngoing(true)
            setDeleteIntent(startAgainIntent)
            setUsesChronometer(true)
            addAction(
                R.drawable.ic_close_24dp,
                "Stop",
                exitPendingIntent,
            )
        }

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    Notifications.ID_TORRENT_SERVER,
                    builder.build(),
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
                )
            } else {
                startForeground(Notifications.ID_TORRENT_SERVER, builder.build())
            }
        } catch (e: Exception) {
            // Post-budget (dataSync 6h cap spent) or background-start
            // denial: stop cleanly instead of letting the exception
            // kill the process.
            logcat(LogPriority.ERROR, e) { "Failed to enter foreground; stopping torrent server" }
            // startServer() was launched just before this call:
            // mark stopped and cancel so its async completion
            // cannot leave the native server running after this
            // stop (see the stopped checks in startServer).
            stopped = true
            serviceScope.cancel()
            TorrServer.stopServer()
            stopSelf()
        }
    }

    companion object {
        const val ACTION_START = "start_torrent_server"
        const val ACTION_STOP = "stop_torrent_server"
        val applicationContext = Injekt.get<Application>()
        val api = Injekt.get<TorrentServerApi>()

        suspend fun start() {
            try {
                val intent =
                    Intent(applicationContext, TorrentServerService::class.java).apply {
                        action = ACTION_START
                    }
                applicationContext.startService(intent)
                wait(10)
            } catch (e: Exception) {
                logcat(LogPriority.DEBUG, e) { "Failed to start torrent service" }
                e.printStackTrace()
            }
        }

        fun stop() {
            try {
                val intent =
                    Intent(applicationContext, TorrentServerService::class.java).apply {
                        action = ACTION_STOP
                    }
                applicationContext.startService(intent)
            } catch (e: Exception) {
                logcat(LogPriority.DEBUG, e) { "Failed to stop torrent service" }
                e.printStackTrace()
            }
        }

        suspend fun wait(timeout: Int = -1): Boolean {
            var count = 0
            if (timeout < 0) {
                count = -20
            }
            while (api.echo() == "") {
                delay(1.seconds)
                count++
                if (count > timeout) {
                    return false
                }
            }
            return true
        }
    }
}

package eu.kanade.tachiyomi.data.player.service

import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.BitmapFactory
import android.os.Build
import eu.kanade.tachiyomi.BuildConfig
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.animesource.model.HttpServer
import eu.kanade.tachiyomi.animesource.online.AnimeHttpSource
import eu.kanade.tachiyomi.data.notification.Notifications
import eu.kanade.tachiyomi.util.system.notificationBuilder
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import logcat.LogPriority
import tachiyomi.core.common.i18n.stringResource
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.source.anime.service.AnimeSourceManager
import tachiyomi.i18n.MR
import tachiyomi.i18n.action_close
import tachiyomi.i18n.aniyomi.AYMR
import tachiyomi.i18n.aniyomi.http_server_is_running
import uy.kohesive.injekt.injectLazy

class HttpServerService : Service() {

    private var httpServer: HttpServer? = null
    private val sourceManager: AnimeSourceManager by injectLazy()

    override fun onBind(intent: Intent?) = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }

        // Enter the foreground state first: the service is started via
        // startForegroundService, which requires startForeground within
        // a few seconds, and server startup must not eat that budget.
        val stopIntent = Intent(this, HttpServerService::class.java).apply {
            action = ACTION_STOP
        }
        val pendingStopIntent = PendingIntent.getService(
            this,
            0,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val builder = notificationBuilder(Notifications.CHANNEL_HTTP_SERVER) {
            setLargeIcon(BitmapFactory.decodeResource(resources, R.drawable.ic_verse_launcher_foreground))
            setSmallIcon(R.drawable.ic_dns_24dp)
            addAction(
                R.drawable.ic_close_24dp,
                stringResource(MR.strings.action_close),
                pendingStopIntent,
            )
            setContentText(stringResource(AYMR.strings.http_server_is_running))
            setAutoCancel(false)
            setOngoing(true)
            setUsesChronometer(true)
        }

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    Notifications.ID_HTTP_SERVER,
                    builder.build(),
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
                )
            } else {
                startForeground(Notifications.ID_HTTP_SERVER, builder.build())
            }
        } catch (e: Exception) {
            // Post-budget (dataSync 6h cap spent) or background-start
            // denial: stop cleanly instead of letting the exception
            // kill the process.
            logcat(LogPriority.ERROR, e) { "Failed to enter foreground; stopping http server" }
            _isRunning.update { _ -> false }
            httpServer?.stop()
            stopSelf()
            return START_NOT_STICKY
        }

        if (isRunning.value) {
            _isRunning.update { _ -> false }
            httpServer?.stop()
        }

        val sourceId = intent?.getLongExtra(EXTRA_SOURCE_ID, -1L) ?: -1L
        val server = (sourceManager.get(sourceId) as? AnimeHttpSource)?.createHttpServer()

        if (server == null) {
            stopSelf()
            return START_NOT_STICKY
        } else {
            httpServer = server
        }

        try {
            httpServer?.start()
            port = httpServer?.listeningPort ?: 0
        } catch (e: Exception) {
            logcat(LogPriority.ERROR, e) { "Failed to start http server" }
            stopSelf()
            return START_NOT_STICKY
        }

        _isRunning.update { _ -> true }

        return START_STICKY
    }

    // API 34 timeout callback. dataSync services get a cumulative
    // 6h/24h budget on API 35+; without this the system kills the
    // process (RemoteServiceException) with the server still
    // running. Stop the server, surface the stopped state, and stop.
    override fun onTimeout(startId: Int) {
        handleTimeout()
    }

    // API 35+ timeout callback (dataSync budget): same clean stop.
    override fun onTimeout(startId: Int, fgsType: Int) {
        handleTimeout()
    }

    private fun handleTimeout() {
        logcat(LogPriority.ERROR) { "Http server service timed out by the system; stopping" }
        _isRunning.update { _ -> false }
        httpServer?.stop()
        stopSelf()
    }

    override fun onDestroy() {
        _isRunning.update { _ -> false }
        httpServer?.stop()
        super.onDestroy()
    }

    companion object {
        private const val NAME = "HttpServerSerivce"
        private val ACTION_STOP = "${BuildConfig.APPLICATION_ID}.$NAME.ACTION_STOP"
        const val EXTRA_SOURCE_ID = "$NAME.EXTRA.SOURCE.ID"

        fun resetIsRunning() {
            _isRunning.update { _ -> false }
        }

        private val _isRunning = MutableStateFlow(false)
        val isRunning = _isRunning.asStateFlow()

        @Volatile
        var port: Int = 0
    }
}

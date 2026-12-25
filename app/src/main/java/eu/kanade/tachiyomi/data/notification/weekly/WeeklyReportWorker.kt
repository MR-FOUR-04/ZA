package eu.kanade.tachiyomi.data.notification.weekly

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.data.stats.ActivityRepository
import eu.kanade.tachiyomi.data.stats.StatsPreferences
import eu.kanade.tachiyomi.data.stats.WeeklyReportPayload
import eu.kanade.tachiyomi.ui.main.MainActivity
import eu.kanade.tachiyomi.util.system.workManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import tachiyomi.core.common.i18n.stringResource
import tachiyomi.core.common.preference.PreferenceStore
import tachiyomi.domain.stats.VerseStatsLogic
import tachiyomi.i18n.MR
import tachiyomi.i18n.verse_weekly_channel_name
import tachiyomi.i18n.verse_weekly_notification_body
import tachiyomi.i18n.verse_weekly_notification_comeback
import tachiyomi.i18n.verse_weekly_notification_share
import tachiyomi.i18n.verse_weekly_notification_title
import tachiyomi.i18n.verse_weekly_notification_view
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.concurrent.TimeUnit

/**
 * Weekly report notification (owner addition to idea 8).
 *
 * One-time WorkManager chain (not periodic, so timezone/DST changes cannot
 * drift it): each run generates the immutable snapshot for the complete
 * week, applies the zero-week comeback rule, pushes at most one aggregate
 * notification (never work titles, lock-screen safe), then schedules the
 * next occurrence. Dedupe is the verse_weekly_reports ledger row.
 */
class WeeklyReportWorker(
    private val context: Context,
    workerParams: WorkerParameters,
) : CoroutineWorker(context, workerParams) {

    override suspend fun doWork(): Result {
        // Captured before anything else: a delete-all landing mid-run
        // bumps the epoch and generation drops instead of resurrecting.
        val deleteEpoch = ActivityRepository.currentDeleteEpoch()
        val preferences = StatsPreferences(Injekt.get<PreferenceStore>())
        val enabled = preferences.weeklyReportEnabled().get()

        val weekStart = inputData.getString(KEY_WEEK_START)?.let {
            runCatching { LocalDate.parse(it) }.getOrNull()
        }
        val weekEnd = inputData.getString(KEY_WEEK_END)?.let {
            runCatching { LocalDate.parse(it) }.getOrNull()
        }
        val dueMillis = inputData.getLong(KEY_DUE_MILLIS, 0L)
        if (weekStart == null || weekEnd == null || weekEnd != weekStart.plusDays(6)) {
            WeeklyReportScheduler.schedule(context)
            return Result.success()
        }

        val repository = ActivityRepository()
        val weekKey = VerseStatsLogic.weekKey(weekStart)
        val rows = repository.weeklyReportRows()
        val existingKeys = rows.map { it.week_key }.toSet()
        val latestAlreadyHandled = rows
            .firstOrNull { it.week_key == weekKey }?.notified_at != null

        // Backfill every missed complete week, oldest first, bounded at
        // 12. Older weeks generate silently; only the latest may push.
        // Disabled notifications still generate snapshots (no push) and
        // reschedule, so history has no holes when re-enabled.
        val missed = VerseStatsLogic.missedWeekStarts(weekStart, existingKeys)
        var latestPayload: WeeklyReportPayload? = null
        for (missedStart in missed) {
            val isLatest = missedStart == weekStart
            val payload = if (isLatest && enabled && !latestAlreadyHandled) {
                // Decide comeback before generating so the flag lands on
                // the snapshot itself.
                val stats = repository.periodStats(missedStart, missedStart.plusDays(6))
                val prevStats = repository.periodStats(
                    missedStart.minusDays(7),
                    missedStart.minusDays(1),
                )
                val decision = VerseStatsLogic.weeklyPushDecision(
                    thisWeekActive = !stats.isEmpty,
                    lastWeekActive = !prevStats.isEmpty,
                    comebackAlreadySent = preferences.lastComebackWeekKey().get() == weekKey,
                )
                val generated = repository.generateWeeklyReport(
                    missedStart,
                    missedStart.plusDays(6),
                    comeback = decision ==
                        VerseStatsLogic.WeeklyPushDecision.SEND_COMEBACK,
                    deleteEpoch = deleteEpoch,
                )
                if (generated != null) {
                    val due = LocalDateTime.ofInstant(
                        java.time.Instant.ofEpochMilli(dueMillis),
                        ZoneId.systemDefault(),
                    )
                    val tooLate = dueMillis > 0 &&
                        VerseStatsLogic.isPushTooLate(due, LocalDateTime.now())
                    if (!tooLate) {
                        when (decision) {
                            VerseStatsLogic.WeeklyPushDecision.SEND ->
                                notifyReport(generated, comeback = false)

                            VerseStatsLogic.WeeklyPushDecision.SEND_COMEBACK -> {
                                notifyReport(generated, comeback = true)
                                preferences.lastComebackWeekKey().set(weekKey)
                            }

                            VerseStatsLogic.WeeklyPushDecision.SKIP -> Unit
                        }
                    }
                }
                generated
            } else {
                repository.generateWeeklyReport(
                    missedStart,
                    missedStart.plusDays(6),
                    deleteEpoch = deleteEpoch,
                )
            }
            if (payload == null) {
                // Delete epoch moved: stop generating entirely.
                WeeklyReportScheduler.schedule(context)
                return Result.success()
            }
            if (isLatest) latestPayload = payload
            // Ledger: handled exactly once, even when the push is skipped,
            // too late, or notifications are disabled, so catch-up
            // scheduling can never re-notify this week.
            repository.markWeeklyReportNotified(VerseStatsLogic.weekKey(missedStart))
        }
        if (latestPayload == null && !latestAlreadyHandled) {
            // Latest snapshot already existed (e.g. generated from Stats)
            // but was never handled: mark handled without pushing stale.
            repository.markWeeklyReportNotified(weekKey)
        }
        WeeklyReportScheduler.schedule(context)
        return Result.success()
    }

    private fun notifyReport(payload: WeeklyReportPayload, comeback: Boolean) {
        if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) return
        ensureChannel(context)
        val body = if (comeback) {
            context.stringResource(MR.strings.verse_weekly_notification_comeback)
        } else {
            // Aggregates only: no work titles ever leave the app here.
            context.stringResource(
                MR.strings.verse_weekly_notification_body,
                payload.chapters,
                payload.episodes,
                formatDuration(payload.activeSeconds),
                payload.streakCurrent,
            )
        }
        val viewIntent = reportIntent(payload.weekKey, share = false)
        val viewPending = PendingIntent.getActivity(
            context,
            NOTIFICATION_ID,
            viewIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val sharePending = PendingIntent.getActivity(
            context,
            NOTIFICATION_ID + 1,
            reportIntent(payload.weekKey, share = true),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(context.stringResource(MR.strings.verse_weekly_notification_title))
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(viewPending)
            .setAutoCancel(true)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(
                NotificationCompat.Builder(context, CHANNEL_ID)
                    .setSmallIcon(R.drawable.ic_launcher_foreground)
                    .setContentTitle(
                        context.stringResource(MR.strings.verse_weekly_notification_title),
                    )
                    .build(),
            )
            .addAction(
                0,
                context.stringResource(MR.strings.verse_weekly_notification_view),
                viewPending,
            )
            .addAction(
                0,
                context.stringResource(MR.strings.verse_weekly_notification_share),
                sharePending,
            )
            .build()
        try {
            NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, notification)
        } catch (_: SecurityException) {
            // POST_NOTIFICATIONS denied between check and notify: report is
            // still generated and waiting in Stats; never crash the worker.
        }
    }

    private fun reportIntent(weekKey: String, share: Boolean): Intent =
        Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_WEEKLY_REPORT_WEEK_KEY, weekKey)
            putExtra(EXTRA_WEEKLY_REPORT_SHARE, share)
        }

    companion object {
        const val CHANNEL_ID = "verse_weekly_report_channel"

        // -701 is incognito mode; -1101/-1102 calendar, -1103 share action.
        const val NOTIFICATION_ID = -1104
        const val EXTRA_WEEKLY_REPORT_WEEK_KEY = "verse_weekly_report_week_key"
        const val EXTRA_WEEKLY_REPORT_SHARE = "verse_weekly_report_share"
        internal const val KEY_WEEK_START = "week_start"
        internal const val KEY_WEEK_END = "week_end"
        internal const val KEY_DUE_MILLIS = "due_millis"

        fun ensureChannel(context: Context) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
            val manager = context.getSystemService(NotificationManager::class.java) ?: return
            if (manager.getNotificationChannel(CHANNEL_ID) != null) return
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    context.stringResource(MR.strings.verse_weekly_channel_name),
                    NotificationManager.IMPORTANCE_DEFAULT,
                ),
            )
        }

        fun formatDuration(activeSeconds: Long): String {
            val hours = activeSeconds / 3600
            val minutes = (activeSeconds % 3600) / 60
            return if (hours > 0) "${hours}h ${minutes}m" else "${minutes}m"
        }
    }
}

object WeeklyReportScheduler {

    private const val UNIQUE_WORK = "verse_weekly_report"

    // schedule() calls race (app start, boot, settings, worker): serialize
    // them and let only the latest call enqueue, so a stale async compute
    // can never overwrite a newer schedule.
    private val scheduleLock = Any()
    private var scheduleGeneration = 0L

    /**
     * (Re)schedules the next report. Safe to call on app start, boot,
     * timezone/time change and settings change: unique work REPLACE means
     * there is never more than one pending report. If the most recent due
     * report is unhandled, it fires as catch-up (quiet-hours aware);
     * more than 48h late the snapshot still generates but no stale push
     * is sent.
     */
    fun schedule(context: Context) {
        val appContext = context.applicationContext
        val preferences = StatsPreferences(Injekt.get<PreferenceStore>())
        // Disabled notifications do not cancel the chain: the worker still
        // generates snapshots silently and reschedules (no push).
        val generation = synchronized(scheduleLock) { ++scheduleGeneration }
        CoroutineScope(Dispatchers.IO).launch {
            val now = LocalDateTime.now()
            val reportDay = preferences.reportDayOfWeek()
            val reportTime = preferences.reportTime()
            val weekStartDay = preferences.weekStartDay()

            // Most recent occurrence at or before now.
            var lastDue = LocalDateTime.of(now.toLocalDate(), reportTime)
            while (lastDue.dayOfWeek != reportDay || lastDue.isAfter(now)) {
                lastDue = lastDue.minusDays(1)
            }
            val lastDueAdjusted = VerseStatsLogic.applyQuietHours(
                lastDue,
                preferences.quietStart(),
                preferences.quietEnd(),
            )
            val (lastWeekStart, lastWeekEnd) = VerseStatsLogic.reportWeekRange(
                lastDue.toLocalDate(),
                weekStartDay,
            )
            val repository = ActivityRepository()
            val lastHandled = repository.weeklyReportRows()
                .firstOrNull { it.week_key == VerseStatsLogic.weekKey(lastWeekStart) }
                ?.notified_at != null
            // An unhandled complete week always gets its snapshot, even
            // when the push is >48h late (worker then skips the push).
            // Push catch-up respects quiet hours; silent generation of a
            // too-late snapshot does not need to wait.
            val catchUp = !lastHandled && lastWeekEnd.isBefore(now.toLocalDate())
            val catchUpDue = if (VerseStatsLogic.isPushTooLate(lastDueAdjusted, now)) {
                now
            } else {
                VerseStatsLogic.applyQuietHours(now, preferences.quietStart(), preferences.quietEnd())
            }

            val (due, weekStart, weekEnd) = if (catchUp) {
                Triple(catchUpDue, lastWeekStart, lastWeekEnd)
            } else {
                val nextDue = VerseStatsLogic.nextReportDateTime(now, reportDay, reportTime)
                val adjusted = VerseStatsLogic.applyQuietHours(
                    nextDue,
                    preferences.quietStart(),
                    preferences.quietEnd(),
                )
                val range = VerseStatsLogic.reportWeekRange(nextDue.toLocalDate(), weekStartDay)
                Triple(adjusted, range.first, range.second)
            }

            val delayMillis = Duration.between(now, due).toMillis().coerceAtLeast(0)
            // Too-late math uses the original due instant, not the
            // quiet-hours-deferred catch-up instant.
            val originalDue = if (catchUp) lastDueAdjusted else due
            val request = OneTimeWorkRequestBuilder<WeeklyReportWorker>()
                .setInitialDelay(delayMillis, TimeUnit.MILLISECONDS)
                .setInputData(
                    workDataOf(
                        WeeklyReportWorker.KEY_WEEK_START to weekStart.toString(),
                        WeeklyReportWorker.KEY_WEEK_END to weekEnd.toString(),
                        WeeklyReportWorker.KEY_DUE_MILLIS to originalDue
                            .atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(),
                    ),
                )
                .addTag(UNIQUE_WORK)
                .build()
            synchronized(scheduleLock) {
                if (generation == scheduleGeneration) {
                    appContext.workManager.enqueueUniqueWork(
                        UNIQUE_WORK,
                        ExistingWorkPolicy.REPLACE,
                        request,
                    )
                }
            }
        }
    }
}

/** Reschedules the weekly report after boot / timezone / clock changes. */
class WeeklyReportRescheduleReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        WeeklyReportScheduler.schedule(context)
    }
}

package eu.kanade.tachiyomi.data.calendar

import android.Manifest
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.core.common.Constants
import eu.kanade.tachiyomi.ui.main.MainActivity
import eu.kanade.tachiyomi.util.system.buildNotificationChannel
import eu.kanade.tachiyomi.util.system.notificationBuilder
import eu.kanade.tachiyomi.util.system.notify
import tachiyomi.core.common.i18n.stringResource
import tachiyomi.domain.calendar.CalendarItem
import tachiyomi.domain.calendar.ReleaseKind
import tachiyomi.i18n.MR
import tachiyomi.i18n.verse_calendar_airing_body
import tachiyomi.i18n.verse_calendar_airing_title
import tachiyomi.i18n.verse_calendar_channel_reminders
import tachiyomi.i18n.verse_calendar_digest_body
import tachiyomi.i18n.verse_calendar_digest_line
import tachiyomi.i18n.verse_calendar_digest_title
import tachiyomi.i18n.verse_calendar_generic_work
import tachiyomi.i18n.verse_calendar_mute_action
import tachiyomi.i18n.verse_calendar_notification_generic
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

/**
 * Posts release reminders. Privacy rules are structural, not
 * cosmetic: notification text is work title + episode/chapter
 * number + time only — never chapter/episode titles (spoilers),
 * never source names. Adult titles become a generic label when
 * the hide-adult-titles setting is on (default), and every
 * notification carries a generic public version for the lock
 * screen ([NotificationCompat.VISIBILITY_PRIVATE]).
 */
class ReleaseNotifier(
    private val context: Context,
    private val preferences: CalendarPreferences = CalendarPreferences(),
) {

    fun ensureChannel() {
        NotificationManagerCompat.from(context).createNotificationChannel(
            buildNotificationChannel(
                CHANNEL_RELEASE_REMINDERS,
                NotificationManagerCompat.IMPORTANCE_DEFAULT,
            ) {
                setName(context.stringResource(MR.strings.verse_calendar_channel_reminders))
            },
        )
    }

    /**
     * Airing reminders: individual notifications up to
     * [MAX_INDIVIDUAL], one grouped summary beyond that so a busy
     * evening cannot flood the shade. Returns true when a
     * notification actually posted.
     */
    fun notifyAiring(items: List<CalendarItem>, quietNow: Boolean): Boolean {
        if (items.isEmpty() || !hasNotificationPermission()) return false
        ensureChannel()
        if (items.size > MAX_INDIVIDUAL) {
            val lines = items.map { airingLine(it) }
            val notification = baseBuilder(quietNow)
                .setContentTitle(
                    context.stringResource(MR.strings.verse_calendar_airing_title),
                )
                .setContentText(lines.first())
                .setStyle(
                    NotificationCompat.InboxStyle().also { style ->
                        lines.forEach { style.addLine(it) }
                    },
                )
                .setContentIntent(calendarPendingIntent())
                .setGroup(GROUP_RELEASE_REMINDERS)
                .setGroupSummary(true)
                .build()
            context.notify(ID_AIRING_SUMMARY, notification)
            return true
        }
        for (item in items) {
            val notification = baseBuilder(quietNow)
                .setContentTitle(displayTitle(item))
                .setContentText(airingLine(item, includeTitle = false))
                .setContentIntent(workPendingIntent(item))
                .setGroup(GROUP_RELEASE_REMINDERS)
                .addAction(
                    R.drawable.ic_close_24dp,
                    context.stringResource(MR.strings.verse_calendar_mute_action),
                    mutePendingIntent(item),
                )
                .build()
            // Tag by kind: manga and anime ids overlap.
            NotificationManagerCompat.from(context)
                .notify(TAG_AIRING + item.kind.name, item.workId.hashCode(), notification)
        }
        return true
    }

    /**
     * One grouped morning digest of steady manga expected today.
     * Returns true when the digest actually posted.
     */
    fun notifyDigest(items: List<CalendarItem>, quietNow: Boolean): Boolean {
        if (items.isEmpty() || !hasNotificationPermission()) return false
        ensureChannel()
        val lines = items.map { item ->
            context.stringResource(
                MR.strings.verse_calendar_digest_line,
                displayTitle(item),
                formatNumber(item.number),
            )
        }
        val notification = baseBuilder(quietNow)
            .setContentTitle(context.stringResource(MR.strings.verse_calendar_digest_title))
            .setContentText(
                context.stringResource(MR.strings.verse_calendar_digest_body, items.size),
            )
            .setStyle(
                NotificationCompat.InboxStyle().also { style ->
                    lines.forEach { style.addLine(it) }
                },
            )
            .setContentIntent(calendarPendingIntent())
            .setGroup(GROUP_RELEASE_REMINDERS)
            .build()
        context.notify(ID_MANGA_DIGEST, notification)
        return true
    }

    private fun hasNotificationPermission(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED

    private fun baseBuilder(quietNow: Boolean): NotificationCompat.Builder {
        val publicVersion = context.notificationBuilder(CHANNEL_RELEASE_REMINDERS) {
            setSmallIcon(R.drawable.ic_ani)
            setContentTitle(
                context.stringResource(MR.strings.verse_calendar_notification_generic),
            )
        }.build()
        return context.notificationBuilder(CHANNEL_RELEASE_REMINDERS) {
            setSmallIcon(R.drawable.ic_ani)
            setAutoCancel(true)
            setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            setPublicVersion(publicVersion)
            // Belt and braces: the planner already defers out of
            // quiet hours, but a late worker must never buzz.
            if (quietNow) setSilent(true)
        }
    }

    private fun displayTitle(item: CalendarItem): String =
        if (item.isAdult && preferences.hideAdultTitles().get()) {
            context.stringResource(MR.strings.verse_calendar_generic_work)
        } else {
            item.title
        }

    private fun airingLine(item: CalendarItem, includeTitle: Boolean = true): String {
        val time = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT)
            .withLocale(Locale.getDefault())
            .format(Instant.ofEpochMilli(item.atMs).atZone(ZoneId.systemDefault()))
        val body = context.stringResource(
            MR.strings.verse_calendar_airing_body,
            formatNumber(item.number),
            time,
        )
        return if (includeTitle) "${displayTitle(item)} · $body" else body
    }

    private fun formatNumber(number: Double?): String {
        if (number == null) return ""
        return if (number == number.toLong().toDouble()) {
            number.toLong().toString()
        } else {
            // Western digits always, even in Arabic UI.
            String.format(Locale.US, "%.1f", number)
        }
    }

    /** Tap opens the work detail; the episode may not be on the
     * source yet, so never deep-link straight into the player. */
    private fun workPendingIntent(item: CalendarItem): PendingIntent {
        val intent = Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)
        when (item.kind) {
            ReleaseKind.ANIME ->
                intent
                    .setAction(Constants.SHORTCUT_ANIME)
                    .putExtra(Constants.ANIME_EXTRA, item.workId)

            ReleaseKind.MANGA ->
                intent
                    .setAction(Constants.SHORTCUT_MANGA)
                    .putExtra(Constants.MANGA_EXTRA, item.workId)
        }
        return PendingIntent.getActivity(
            context,
            (item.kind.name + item.workId).hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    /** Digest/summary tap opens Updates; MainActivity wiring reads
     * [EXTRA_OPEN_CALENDAR] to land on the Calendar segment. */
    private fun calendarPendingIntent(): PendingIntent {
        val intent = Intent(context, MainActivity::class.java)
            .setAction(Constants.SHORTCUT_UPDATES)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)
            .putExtra(EXTRA_OPEN_CALENDAR, true)
        return PendingIntent.getActivity(
            context,
            ID_MANGA_DIGEST,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    /**
     * "Mute this work" action. No broadcast receiver is declared
     * for this feature, so the action opens MainActivity with
     * [EXTRA_MUTE_WORK]; the wiring there applies the mute and
     * cancels this notification. See the batch report.
     */
    private fun mutePendingIntent(item: CalendarItem): PendingIntent {
        val intent = Intent(context, MainActivity::class.java)
            .setAction(Constants.SHORTCUT_UPDATES)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)
            .putExtra(EXTRA_OPEN_CALENDAR, true)
            .putExtra(EXTRA_MUTE_WORK, item.workKey)
        return PendingIntent.getActivity(
            context,
            ("mute" + item.workKey).hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    companion object {
        // Owned here until Notifications.kt gains the channel;
        // ensureChannel() is idempotent.
        const val CHANNEL_RELEASE_REMINDERS = "release_reminders_channel"
        const val GROUP_RELEASE_REMINDERS = "eu.kanade.tachiyomi.RELEASE_REMINDERS"

        // -1101 belongs to the Enhance queue foreground service;
        // sharing it made the airing summary and the colorize
        // progress notification replace each other. -1103 is free
        // in the Notifications registry (weekly report uses -701,
        // translate queue -1001/-1002, digest keeps -1102).
        const val ID_AIRING_SUMMARY = -1103
        const val ID_MANGA_DIGEST = -1102
        const val TAG_AIRING = "release_airing_"
        const val EXTRA_OPEN_CALENDAR = "verse_calendar_open"
        const val EXTRA_MUTE_WORK = "verse_calendar_mute_work"
        private const val MAX_INDIVIDUAL = 3
    }
}

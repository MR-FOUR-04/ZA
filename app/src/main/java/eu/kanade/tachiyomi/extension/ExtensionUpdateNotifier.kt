package eu.kanade.tachiyomi.extension

import android.content.Context
import eu.kanade.tachiyomi.data.notification.Notifications
import eu.kanade.tachiyomi.util.system.cancelNotification

class ExtensionUpdateNotifier(
    private val context: Context,
) {

    @Suppress("UNUSED_PARAMETER")
    fun promptUpdates(names: List<String>, anime: Boolean = false) {
        // Silent by design: extension updates stay available inside Sources
        // without spamming the user's lock screen or notification shade.
        dismiss()
    }

    fun dismiss() {
        context.cancelNotification(Notifications.ID_UPDATES_TO_EXTS)
    }
}

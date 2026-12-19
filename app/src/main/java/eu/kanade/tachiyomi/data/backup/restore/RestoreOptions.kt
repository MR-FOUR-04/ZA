package eu.kanade.tachiyomi.data.backup.restore

import dev.icerock.moko.resources.StringResource
import kotlinx.collections.immutable.persistentListOf
import tachiyomi.i18n.MR
import tachiyomi.i18n.aniyomi.AYMR
import tachiyomi.i18n.aniyomi.custom_button_settings
import tachiyomi.i18n.app_settings
import tachiyomi.i18n.categories
import tachiyomi.i18n.extensionStores
import tachiyomi.i18n.label_extensions
import tachiyomi.i18n.label_library
import tachiyomi.i18n.source_settings

data class RestoreOptions(
    val libraryEntries: Boolean = true,
    val categories: Boolean = true,
    val appSettings: Boolean = true,
    val extensionStores: Boolean = true,
    val customButtons: Boolean = true,
    val sourceSettings: Boolean = true,
    val extensions: Boolean = false,
) {

    fun asBooleanArray() = booleanArrayOf(
        libraryEntries,
        categories,
        appSettings,
        extensionStores,
        customButtons,
        sourceSettings,
        extensions,
    )

    fun canRestore() = libraryEntries ||
        categories ||
        appSettings ||
        extensionStores ||
        customButtons ||
        sourceSettings ||
        extensions

    companion object {
        val options = persistentListOf(
            Entry(
                label = MR.strings.label_library,
                getter = RestoreOptions::libraryEntries,
                setter = { options, enabled -> options.copy(libraryEntries = enabled) },
            ),
            Entry(
                label = MR.strings.categories,
                getter = RestoreOptions::categories,
                setter = { options, enabled -> options.copy(categories = enabled) },
            ),
            Entry(
                label = MR.strings.app_settings,
                getter = RestoreOptions::appSettings,
                setter = { options, enabled -> options.copy(appSettings = enabled) },
            ),
            Entry(
                label = MR.strings.extensionStores,
                getter = RestoreOptions::extensionStores,
                setter = { options, enabled -> options.copy(extensionStores = enabled) },
            ),
            Entry(
                label = AYMR.strings.custom_button_settings,
                getter = RestoreOptions::customButtons,
                setter = { options, enabled -> options.copy(customButtons = enabled) },
            ),
            Entry(
                label = MR.strings.source_settings,
                getter = RestoreOptions::sourceSettings,
                setter = { options, enabled -> options.copy(sourceSettings = enabled) },
            ),
            Entry(
                label = MR.strings.label_extensions,
                getter = RestoreOptions::extensions,
                setter = { options, enabled -> options.copy(extensions = enabled) },
            ),
        )

        // WorkManager input persists across app updates: an array written
        // by an older build can be shorter than this decoder expects.
        // Missing entries fall back to the constructor defaults instead
        // of throwing IndexOutOfBoundsException.
        fun fromBooleanArray(array: BooleanArray) = RestoreOptions(
            libraryEntries = array.getOrElse(0) { true },
            categories = array.getOrElse(1) { true },
            appSettings = array.getOrElse(2) { true },
            extensionStores = array.getOrElse(3) { true },
            customButtons = array.getOrElse(4) { true },
            sourceSettings = array.getOrElse(5) { true },
            extensions = array.getOrElse(6) { false },
        )
    }

    data class Entry(
        val label: StringResource,
        val getter: (RestoreOptions) -> Boolean,
        val setter: (RestoreOptions, Boolean) -> RestoreOptions,
    )
}

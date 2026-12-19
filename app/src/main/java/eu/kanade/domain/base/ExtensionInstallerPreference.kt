package eu.kanade.domain.base

import android.content.Context
import eu.kanade.domain.base.BasePreferences.ExtensionInstaller
import eu.kanade.tachiyomi.util.system.hasMiuiPackageInstaller
import eu.kanade.tachiyomi.util.system.isShizukuInstalled
import kotlinx.coroutines.CoroutineScope
import tachiyomi.core.common.preference.Preference
import tachiyomi.core.common.preference.PreferenceStore
import tachiyomi.core.common.preference.getEnum

class ExtensionInstallerPreference(
    private val context: Context,
    preferenceStore: PreferenceStore,
) : Preference<ExtensionInstaller> {

    private val basePref = preferenceStore.getEnum(key(), defaultValue())

    override fun key() = "extension_installer"

    val entries get() = ExtensionInstaller.entries.run {
        if (context.hasMiuiPackageInstaller) {
            filter { it != ExtensionInstaller.PACKAGEINSTALLER }
        } else {
            toList()
        }
    }

    /**
     * Verse installs extensions silently in-app by default (PRIVATE), so
     * "Download all sources" never fires a system installer prompt per
     * extension. The system installers stay available in Advanced
     * settings for users who explicitly want them.
     */
    override fun defaultValue() = ExtensionInstaller.PRIVATE

    // One-time migration: only an unset installer moves to the
    // PRIVATE default. Any stored value is an explicit choice —
    // LEGACY included — and is always respected.
    private val privateMigrationDone = preferenceStore.getBoolean(
        "verse_installer_private_migrated",
        false,
    )

    private fun check(value: ExtensionInstaller): ExtensionInstaller {
        when (value) {
            ExtensionInstaller.PACKAGEINSTALLER -> {
                if (context.hasMiuiPackageInstaller) return ExtensionInstaller.LEGACY
            }

            ExtensionInstaller.SHIZUKU -> {
                if (!context.isShizukuInstalled) return defaultValue()
            }

            else -> {}
        }
        return value
    }

    override fun get(): ExtensionInstaller {
        var value = basePref.get()
        if (!privateMigrationDone.get()) {
            privateMigrationDone.set(true)
            if (!basePref.isSet()) {
                value = ExtensionInstaller.PRIVATE
                basePref.set(value)
            }
        }
        val checkedValue = check(value)
        if (value != checkedValue) {
            basePref.set(checkedValue)
        }
        return checkedValue
    }

    override fun set(value: ExtensionInstaller) {
        basePref.set(check(value))
    }

    override fun isSet() = basePref.isSet()

    override fun delete() = basePref.delete()

    override fun changes() = basePref.changes()

    override fun stateIn(scope: CoroutineScope) = basePref.stateIn(scope)
}

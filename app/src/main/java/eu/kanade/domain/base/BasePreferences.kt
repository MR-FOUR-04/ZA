package eu.kanade.domain.base

import android.content.Context
import android.content.pm.PackageManager
import dev.icerock.moko.resources.StringResource
import eu.kanade.tachiyomi.util.system.GLUtil
import tachiyomi.core.common.preference.Preference
import tachiyomi.core.common.preference.PreferenceStore
import tachiyomi.i18n.MR
import tachiyomi.i18n.ext_installer_legacy
import tachiyomi.i18n.ext_installer_packageinstaller
import tachiyomi.i18n.ext_installer_private
import tachiyomi.i18n.ext_installer_shizuku

class BasePreferences(
    val context: Context,
    private val preferenceStore: PreferenceStore,
) {

    fun downloadedOnly() = preferenceStore.getBoolean(
        Preference.appStateKey("pref_downloaded_only"),
        false,
    )

    fun incognitoMode() = preferenceStore.getBoolean(Preference.appStateKey("incognito_mode"), false)

    fun extensionInstaller() = ExtensionInstallerPreference(context, preferenceStore)

    fun deviceHasPip() = context.packageManager.hasSystemFeature(
        PackageManager.FEATURE_PICTURE_IN_PICTURE,
    )

    fun shownOnboardingFlow() = preferenceStore.getBoolean(Preference.appStateKey("onboarding_complete"), false)

    /**
     * Verse first-run v2 (language picker + guided tour). Shown once to
     * every user on the first launch of the redesigned first run,
     * including users who completed the old onboarding.
     */
    fun firstRunV2LanguageDone() = preferenceStore.getBoolean(
        Preference.appStateKey("first_run_v2_language_done"),
        false,
    )

    fun firstRunV2TourDone() = preferenceStore.getBoolean(
        Preference.appStateKey("first_run_v2_tour_done"),
        false,
    )

    /**
     * Highest Verse onboarding version the user finished or skipped
     * (see VerseOnboardingLogic.CURRENT_VERSION). 0 = never saw the
     * pager tour; users who finished the old spotlight tour get the
     * condensed What's New sheet once, then this is set.
     */
    fun onboardingVersion() = preferenceStore.getInt(
        Preference.appStateKey("verse_onboarding_version"),
        0,
    )

    /**
     * Dismissal of the "install all sources in your language" tip
     * banner at the top of the Sources room. Shown until closed.
     */
    /** First-entry coach-mark version seen per feature (FeatureCoachMarkHost). */
    fun coachMarkSeenVersion(featureId: String) = preferenceStore.getInt(
        Preference.appStateKey("verse_coach_${featureId}_version"),
        0,
    )

    fun sourcesLanguageTipDismissed() = preferenceStore.getBoolean(
        Preference.appStateKey("verse_sources_language_tip_dismissed"),
        false,
    )

    enum class ExtensionInstaller(val titleRes: StringResource, val requiresSystemPermission: Boolean) {
        LEGACY(MR.strings.ext_installer_legacy, true),
        PACKAGEINSTALLER(MR.strings.ext_installer_packageinstaller, true),
        SHIZUKU(MR.strings.ext_installer_shizuku, false),
        PRIVATE(MR.strings.ext_installer_private, false),
    }

    fun displayProfile() = preferenceStore.getString("pref_display_profile_key", "")

    fun hardwareBitmapThreshold() = preferenceStore.getInt("pref_hardware_bitmap_threshold", GLUtil.SAFE_TEXTURE_LIMIT)

    fun alwaysDecodeLongStripWithSSIV() = preferenceStore.getBoolean("pref_always_decode_long_strip_with_ssiv", false)

    /** Anonymous problem reports (CrashReporter); default on, user can opt out in Settings > Advanced. */
    fun problemReports() = preferenceStore.getBoolean("pref_problem_reports", true)
}

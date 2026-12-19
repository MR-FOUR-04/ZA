package eu.kanade.tachiyomi.data.backup.restore.restorers

import android.content.Context
import android.util.Log
import eu.kanade.tachiyomi.data.backup.create.BackupCreateJob
import eu.kanade.tachiyomi.data.backup.models.BackupCategory
import eu.kanade.tachiyomi.data.backup.models.BackupPreference
import eu.kanade.tachiyomi.data.backup.models.BackupSourcePreferences
import eu.kanade.tachiyomi.data.backup.models.BooleanPreferenceValue
import eu.kanade.tachiyomi.data.backup.models.FloatPreferenceValue
import eu.kanade.tachiyomi.data.backup.models.IntPreferenceValue
import eu.kanade.tachiyomi.data.backup.models.LongPreferenceValue
import eu.kanade.tachiyomi.data.backup.models.StringPreferenceValue
import eu.kanade.tachiyomi.data.backup.models.StringSetPreferenceValue
import eu.kanade.tachiyomi.data.library.anime.AnimeLibraryUpdateJob
import eu.kanade.tachiyomi.data.library.manga.MangaLibraryUpdateJob
import eu.kanade.tachiyomi.source.sourcePreferences
import mihon.domain.extension.manga.model.MangaContentTier
import tachiyomi.core.common.preference.AndroidPreferenceStore
import tachiyomi.core.common.preference.PreferenceStore
import tachiyomi.core.common.preference.plusAssign
import tachiyomi.domain.category.anime.interactor.GetAnimeCategories
import tachiyomi.domain.category.manga.interactor.GetMangaCategories
import tachiyomi.domain.category.model.Category
import tachiyomi.domain.download.service.DownloadPreferences
import tachiyomi.domain.library.service.LibraryPreferences
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

class PreferenceRestorer(
    private val context: Context,
    private val getMangaCategories: GetMangaCategories = Injekt.get(),
    private val getAnimeCategories: GetAnimeCategories = Injekt.get(),
    private val preferenceStore: PreferenceStore = Injekt.get(),
) {
    /**
     * Restores app preferences. Returns true when the
     * clamped content-tier write failed: the restore
     * otherwise succeeded, but the tier stayed as it was,
     * and the caller must say so instead of reporting a
     * clean Done.
     */
    suspend fun restoreApp(
        preferences: List<BackupPreference>,
        backupCategories: List<BackupCategory>?,
    ): Boolean {
        val tierWriteFailed = restorePreferences(
            preferences,
            preferenceStore,
            backupCategories,
            isAppPreferences = true,
        )

        AnimeLibraryUpdateJob.setupTask(context)
        MangaLibraryUpdateJob.setupTask(context)
        BackupCreateJob.setupTask(context)
        return tierWriteFailed
    }

    suspend fun restoreSource(preferences: List<BackupSourcePreferences>) {
        preferences.forEach {
            val sourcePrefs = AndroidPreferenceStore(context, sourcePreferences(it.sourceKey))
            restorePreferences(it.prefs, sourcePrefs)
        }
    }

    /** Returns true only when the clamped tier write failed. */
    private suspend fun restorePreferences(
        toRestore: List<BackupPreference>,
        preferenceStore: PreferenceStore,
        backupCategories: List<BackupCategory>? = null,
        isAppPreferences: Boolean = false,
    ): Boolean {
        val allMangaCategories = if (backupCategories != null) getMangaCategories.await() else emptyList()
        val allAnimeCategories = if (backupCategories != null) getAnimeCategories.await() else emptyList()

        val mangaCategoriesByName = allMangaCategories.associateBy { it.name }
        val animeCategoriesByName = allAnimeCategories.associateBy { it.name }
        val backupCategoriesById = backupCategories?.associateBy { it.id.toString() }.orEmpty()

        val prefs = preferenceStore.getAll()
        // The content tier never restores verbatim: a backup
        // may lower the tier but never raise it, because
        // raising stays behind the content-tier dialog's
        // biometric gate. Both tier keys are skipped in the
        // generic loop below (source-preference restores skip
        // them too, so they can never touch the app tier);
        // app restores write the clamped tier afterwards.
        val clampedTier = if (isAppPreferences) {
            clampedRestoredTier(toRestore, preferenceStore)
        } else {
            null
        }
        toRestore.forEach { (key, value) ->
            if (key == MANGA_CONTENT_TIER_KEY || key == SHOW_NSFW_SOURCE_KEY) {
                return@forEach
            }
            try {
                when (value) {
                    is IntPreferenceValue -> {
                        if (prefs[key] is Int?) {
                            val newValue = if (key == LibraryPreferences.DEFAULT_MANGA_CATEGORY_PREF_KEY) {
                                backupCategoriesById[value.value.toString()]
                                    ?.let { mangaCategoriesByName[it.name]?.id?.toInt() }
                            } else if (key == LibraryPreferences.DEFAULT_ANIME_CATEGORY_PREF_KEY) {
                                backupCategoriesById[value.value.toString()]
                                    ?.let { animeCategoriesByName[it.name]?.id?.toInt() }
                            } else {
                                value.value
                            }

                            newValue?.let { preferenceStore.getInt(key).set(it) }
                        }
                    }

                    is LongPreferenceValue -> {
                        if (prefs[key] is Long?) {
                            preferenceStore.getLong(key).set(value.value)
                        }
                    }

                    is FloatPreferenceValue -> {
                        if (prefs[key] is Float?) {
                            preferenceStore.getFloat(key).set(value.value)
                        }
                    }

                    is StringPreferenceValue -> {
                        if (prefs[key] is String?) {
                            preferenceStore.getString(key).set(value.value)
                        }
                    }

                    is BooleanPreferenceValue -> {
                        if (prefs[key] is Boolean?) {
                            preferenceStore.getBoolean(key).set(value.value)
                        }
                    }

                    is StringSetPreferenceValue -> {
                        if (prefs[key] is Set<*>?) {
                            val restored = restoreCategoriesPreference(
                                key,
                                value.value,
                                preferenceStore,
                                backupCategoriesById,
                                mangaCategoriesByName,
                                animeCategoriesByName,
                            )
                            if (!restored) preferenceStore.getStringSet(key).set(value.value)
                        }
                    }
                }
            } catch (e: Exception) {
                Log.e("PreferenceRestorer", "Failed to restore preference <$key>", e)
            }
        }

        if (clampedTier != null) {
            // Legacy Boolean first, ordinal second, with a
            // best-effort rollback on failure: the tier
            // stays exactly as it was when the write
            // fails (fail-safe direction), and the failure
            // is reported instead of swallowed into Done.
            val tierOrdinalPref = preferenceStore.getInt(MANGA_CONTENT_TIER_KEY, -1)
            val legacyPref = preferenceStore.getBoolean(SHOW_NSFW_SOURCE_KEY, false)
            val previousOrdinal = tierOrdinalPref.get()
            val previousLegacy = legacyPref.get()
            try {
                legacyPref.set(clampedTier == MangaContentTier.ALL)
                tierOrdinalPref.set(clampedTier.ordinal)
            } catch (e: Exception) {
                Log.e("PreferenceRestorer", "Failed to restore content tier", e)
                try {
                    legacyPref.set(previousLegacy)
                } catch (_: Exception) {
                    // Best effort: the ordinal rollback
                    // below still restores the effective
                    // tier whenever an ordinal is stored.
                }
                try {
                    tierOrdinalPref.set(previousOrdinal)
                } catch (_: Exception) {
                    // Best effort only; the failure is
                    // reported either way.
                }
                return true
            }
        }
        return false
    }

    /**
     * The tier an app-preference restore may write, or null
     * when the backup carries neither tier key (the tier is
     * then left untouched). The backup tier resolves from
     * its stored ordinal and legacy Boolean exactly like the
     * live one, fail-safe on malformed values, and clamps
     * to never raise the device's current tier.
     */
    private fun clampedRestoredTier(
        toRestore: List<BackupPreference>,
        preferenceStore: PreferenceStore,
    ): MangaContentTier? {
        val backupOrdinal = toRestore
            .firstOrNull { it.key == MANGA_CONTENT_TIER_KEY }
            ?.value as? IntPreferenceValue
        val backupLegacy = toRestore
            .firstOrNull { it.key == SHOW_NSFW_SOURCE_KEY }
            ?.value as? BooleanPreferenceValue
        if (backupOrdinal == null && backupLegacy == null) return null
        val backupTier = MangaContentTier.resolve(
            backupOrdinal?.value ?: -1,
            backupLegacy?.value ?: false,
        )
        val currentTier = MangaContentTier.resolve(
            preferenceStore.getInt(MANGA_CONTENT_TIER_KEY, -1).get(),
            preferenceStore.getBoolean(SHOW_NSFW_SOURCE_KEY, false).get(),
        )
        return MangaContentTier.clampRestored(currentTier, backupTier)
    }

    private fun restoreCategoriesPreference(
        key: String,
        value: Set<String>,
        preferenceStore: PreferenceStore,
        backupCategoriesById: Map<String, BackupCategory>,
        mangaCategoriesByName: Map<String, Category>,
        animeCategoriesByName: Map<String, Category>,
    ): Boolean {
        val categoryPreferences = LibraryPreferences.categoryPreferenceKeys + DownloadPreferences.categoryPreferenceKeys
        if (key !in categoryPreferences) return false

        val ids = value.flatMap {
            listOf(
                backupCategoriesById[it]?.name?.let { name ->
                    mangaCategoriesByName[name]?.id?.toString()
                },
                backupCategoriesById[it]?.name?.let { name ->
                    animeCategoriesByName[name]?.id?.toString()
                },
            )
        }.filterNotNull()

        if (ids.isNotEmpty()) {
            preferenceStore.getStringSet(key) += ids
        }
        return true
    }
}

// The app content-tier keys, matching SourcePreferences.
// Restores clamp them through MangaContentTier.clampRestored
// instead of writing the backup's values verbatim.
private const val MANGA_CONTENT_TIER_KEY = "manga_content_tier"
private const val SHOW_NSFW_SOURCE_KEY = "show_nsfw_source"

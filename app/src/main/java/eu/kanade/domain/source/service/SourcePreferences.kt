package eu.kanade.domain.source.service

import eu.kanade.domain.source.interactor.SetMigrateSorting
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import mihon.domain.extension.manga.model.MangaContentTier
import mihon.domain.extension.manga.model.MangaContentWarning
import eu.kanade.tachiyomi.util.system.LocaleHelper
import tachiyomi.core.common.preference.Preference
import tachiyomi.core.common.preference.PreferenceStore
import tachiyomi.core.common.preference.getEnum
import tachiyomi.domain.library.model.LibraryDisplayMode
import tachiyomi.domain.work.model.UnifiedSearchLanguage

class SourcePreferences(
    private val preferenceStore: PreferenceStore,
) {

    // Common options

    fun sourceDisplayMode() = preferenceStore.getObject(
        "pref_display_mode_catalogue",
        LibraryDisplayMode.default,
        LibraryDisplayMode.Serializer::serialize,
        LibraryDisplayMode.Serializer::deserialize,
    )

    fun enabledLanguages() = preferenceStore.getStringSet(
        "source_languages",
        LocaleHelper.getDefaultEnabledLanguages(),
    )

    // Verse is clean by default: NSFW sources stay hidden until the user opts in.
    // Drives anime discovery; manga discovery follows mangaContentTier() below.
    fun showNsfwSource() = preferenceStore.getBoolean("show_nsfw_source", false)

    // Stored as an ordinal; -1 means unset, resolved from the legacy Boolean.
    private fun mangaContentTierOrdinal() = preferenceStore.getInt("manga_content_tier", -1)

    /** Effective manga discovery tier, migrating the legacy Boolean on first use. */
    fun mangaContentTier(): MangaContentTier {
        return MangaContentTier.resolve(mangaContentTierOrdinal().get(), showNsfwSource().get())
    }

    fun setMangaContentTier(tier: MangaContentTier) {
        mangaContentTierOrdinal().set(tier.ordinal)
    }

    /**
     * Tier as an Int preference for settings UI: reads resolve the legacy
     * migration, writes store the ordinal.
     */
    fun mangaContentTierPreference(): Preference<Int> {
        val ordinal = mangaContentTierOrdinal()
        return object : Preference<Int> by ordinal {
            override fun get(): Int = mangaContentTier().ordinal

            override fun defaultValue(): Int = MangaContentTier.SAFE_ONLY.ordinal

            override fun changes(): Flow<Int> = mangaContentTierChanges().map { it.ordinal }

            override fun stateIn(scope: CoroutineScope): StateFlow<Int> {
                return changes().stateIn(scope, SharingStarted.Eagerly, get())
            }
        }
    }

    /** Emits the effective tier whenever the tier or its legacy source changes. */
    fun mangaContentTierChanges(): Flow<MangaContentTier> {
        return combine(
            mangaContentTierOrdinal().changes(),
            showNsfwSource().changes(),
        ) { storedOrdinal, legacyShowNsfw ->
            MangaContentTier.resolve(storedOrdinal, legacyShowNsfw)
        }
    }

    /**
     * Manga content-warning tiers visible in discovery: SAFE only by
     * default; the user can raise the tier to include MIXED and NSFW.
     * Installed extensions are never filtered by tier.
     */
    fun enabledMangaContentWarnings(): Set<MangaContentWarning> {
        return mangaContentTier().enabledWarnings()
    }

    /**
     * Unified search language tab (phase 7). Defaults to ALL on first open;
     * selecting a tab saves it as the user's default until they change it.
     */
    fun unifiedSearchLanguage() = preferenceStore.getEnum(
        "unified_search_language",
        UnifiedSearchLanguage.ALL,
    )

    fun migrationSortingMode() = preferenceStore.getEnum(
        "pref_migration_sorting",
        SetMigrateSorting.Mode.ALPHABETICAL,
    )

    fun migrationSortingDirection() = preferenceStore.getEnum(
        "pref_migration_direction",
        SetMigrateSorting.Direction.ASCENDING,
    )

    fun animeExtensionRepos() = preferenceStore.getStringSet("anime_extension_repos", emptySet())

    fun mangaExtensionRepos() = preferenceStore.getStringSet("extension_repos", emptySet())

    fun trustedExtensions() = preferenceStore.getStringSet(
        Preference.appStateKey("trusted_extensions"),
        emptySet(),
    )

    fun globalSearchFilterState() = preferenceStore.getBoolean(
        Preference.appStateKey("has_filters_toggle_state"),
        false,
    )

    // Mixture Sources

    fun disabledAnimeSources() = preferenceStore.getStringSet("hidden_anime_catalogues", emptySet())
    fun disabledMangaSources() = preferenceStore.getStringSet("hidden_catalogues", emptySet())

    fun incognitoAnimeExtensions() = preferenceStore.getStringSet("incognito_anime_extensions", emptySet())
    fun incognitoMangaExtensions() = preferenceStore.getStringSet("incognito_manga_extensions", emptySet())

    fun pinnedAnimeSources() = preferenceStore.getStringSet("pinned_anime_catalogues", emptySet())
    fun pinnedMangaSources() = preferenceStore.getStringSet("pinned_catalogues", emptySet())

    fun lastUsedAnimeSource() = preferenceStore.getLong(
        Preference.appStateKey("last_anime_catalogue_source"),
        -1,
    )
    fun lastUsedMangaSource() = preferenceStore.getLong(
        Preference.appStateKey("last_catalogue_source"),
        -1,
    )

    fun animeExtensionUpdatesCount() = preferenceStore.getInt("animeext_updates_count", 0)
    fun mangaExtensionUpdatesCount() = preferenceStore.getInt("ext_updates_count", 0)

    fun hideInAnimeLibraryItems() = preferenceStore.getBoolean(
        "browse_hide_in_anime_library_items",
        false,
    )

    fun hideInMangaLibraryItems() = preferenceStore.getBoolean(
        "browse_hide_in_library_items",
        false,
    )

    // SY -->

    // fun enableSourceBlacklist() = preferenceStore.getBoolean("eh_enable_source_blacklist", true)

    // fun sourcesTabCategories() = preferenceStore.getStringSet("sources_tab_categories", mutableSetOf())

    // fun sourcesTabCategoriesFilter() = preferenceStore.getBoolean("sources_tab_categories_filter", false)

    // fun sourcesTabSourcesInCategories() = preferenceStore.getStringSet("sources_tab_source_categories", mutableSetOf())

    fun dataSaver() = preferenceStore.getEnum("data_saver", DataSaver.NONE)

    fun dataSaverIgnoreJpeg() = preferenceStore.getBoolean("ignore_jpeg", false)

    fun dataSaverIgnoreGif() = preferenceStore.getBoolean("ignore_gif", true)

    fun dataSaverImageQuality() = preferenceStore.getInt("data_saver_image_quality", 80)

    fun dataSaverImageFormatJpeg() = preferenceStore.getBoolean(
        "data_saver_image_format_jpeg",
        false,
    )

    fun dataSaverServer() = preferenceStore.getString("data_saver_server", "")

    fun dataSaverColorBW() = preferenceStore.getBoolean("data_saver_color_bw", false)

    fun dataSaverExcludedSources() = preferenceStore.getStringSet("data_saver_excluded", emptySet())

    fun dataSaverDownloader() = preferenceStore.getBoolean("data_saver_downloader", true)

    enum class DataSaver {
        NONE,
        BANDWIDTH_HERO,
        WSRV_NL,
        RESMUSH_IT,
    }
    // SY <--
}

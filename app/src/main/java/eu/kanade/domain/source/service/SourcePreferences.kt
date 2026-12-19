package eu.kanade.domain.source.service

import eu.kanade.domain.source.interactor.SetMigrateSorting
import eu.kanade.tachiyomi.util.system.LocaleHelper
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import mihon.domain.extension.manga.model.MangaContentTier
import mihon.domain.extension.manga.model.MangaContentWarning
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

    // Legacy NSFW Boolean from pre-tier builds. Read only to migrate
    // old installs into the content tier (see mangaContentTier); no
    // UI writes it anymore — the tier dialog is the single control.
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
     * Whether explicit-adult (NSFW-warning / conf-3 adult) anime
     * content is visible: only at the ALL tier, so lowering the
     * single content setting hides 18+ everywhere at once. This
     * Boolean governs adult-title filtering only; anime source
     * and extension visibility is warning-aware through
     * [enabledAnimeContentWarnings], so MIXED anime stays
     * visible below ALL.
     */
    fun animeNsfwVisible(): Boolean = mangaContentTier() == MangaContentTier.ALL

    fun animeNsfwVisibleChanges(): Flow<Boolean> =
        mangaContentTierChanges().map { it == MangaContentTier.ALL }

    /**
     * Manga content-warning levels visible in discovery: SAFE and
     * MIXED by default; the user can raise the tier to include
     * NSFW. Installed extensions are never filtered by tier.
     */
    fun enabledMangaContentWarnings(): Set<MangaContentWarning> {
        return mangaContentTier().enabledWarnings()
    }

    /**
     * Anime content-warning levels visible in discovery and
     * search: the same unified tier as manga, so a MIXED anime
     * extension is discoverable below ALL and an NSFW one is
     * not. Installed extensions are never filtered by tier.
     */
    fun enabledAnimeContentWarnings(): Set<MangaContentWarning> {
        return mangaContentTier().enabledWarnings()
    }

    fun animeContentWarningsChanges(): Flow<Set<MangaContentWarning>> =
        mangaContentTierChanges().map { it.enabledWarnings() }

    /**
     * Unified search language tab (phase 7). Defaults to ALL on first open;
     * selecting a tab saves it as the user's default until they change it.
     */
    fun unifiedSearchLanguage() = preferenceStore.getEnum(
        "unified_search_language",
        UnifiedSearchLanguage.ALL,
    )

    /**
     * Unified search language as a plain language code ("" = all).
     * Every installed language persists under its own code; the
     * default carries over the legacy All/Arabic/English choice.
     */
    fun unifiedSearchLanguageCode() = preferenceStore.getString(
        "unified_search_language_code",
        when (unifiedSearchLanguage().get()) {
            UnifiedSearchLanguage.ALL -> ""
            UnifiedSearchLanguage.ARABIC -> "ar"
            UnifiedSearchLanguage.ENGLISH -> "en"
        },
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

    // fun sourcesTabSourcesInCategories() =
    //     preferenceStore.getStringSet("sources_tab_source_categories", mutableSetOf())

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

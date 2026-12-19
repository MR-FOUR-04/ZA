package eu.kanade.tachiyomi.ui.profile

import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.extension.anime.AnimeExtensionManager
import eu.kanade.tachiyomi.extension.manga.MangaExtensionManager
import mihon.domain.extension.manga.model.MangaContentTier
import mihon.domain.extension.manga.model.MangaContentWarning
import tachiyomi.domain.backend.model.VerseListItem
import tachiyomi.domain.entries.anime.model.Anime
import tachiyomi.domain.entries.manga.model.Manga
import tachiyomi.domain.library.unified.UnifiedLibraryLogic
import tachiyomi.source.local.entries.anime.LocalAnimeSource
import tachiyomi.source.local.entries.manga.LocalMangaSource

/**
 * The known-adult rule for list items, shared by the list
 * detail screen and the profile "My lists" previews so both
 * surfaces hide exactly the same titles: a title leaves below
 * ALL when its library source's warning is not enabled at the
 * tier, or when exact (conf-3) metadata marks it adult.
 * Unknown provenance — not in the library, no exact metadata —
 * stays visible, the same documented exception Library uses.
 */

/** Tier snapshot for the known-adult filter, Library's rule. */
internal data class VerseListTierSnapshot(
    val tier: MangaContentTier,
    val mangaWarnings: Map<Long, MangaContentWarning>,
    val animeWarnings: Map<Long, MangaContentWarning>,
    val mangaReady: Boolean,
    val animeReady: Boolean,
) {
    /** Both managers initialized; counts are honest only then. */
    val extensionsReady: Boolean
        get() = mangaReady && animeReady
}

internal fun verseListTierSnapshot(
    sourcePreferences: SourcePreferences,
    mangaExtensionManager: MangaExtensionManager,
    animeExtensionManager: AnimeExtensionManager,
): VerseListTierSnapshot {
    // A source whose id read throws drops out of the warnings
    // map, and a missing warning after initialization reads as
    // unknown provenance (visible). That would leak a broken
    // installed extension's titles below ALL, so an id failure
    // holds readiness down: absent resolves NSFW while the
    // broken source is installed, and the unknown-provenance
    // rule returns once no installed source fails.
    var mangaIdFailure = false
    val mangaWarnings = mangaExtensionManager.installedExtensionsFlow.value
        .flatMap { extension ->
            extension.sources.mapNotNull { source ->
                val id = runCatching { source.id }.getOrNull()
                if (id == null) {
                    mangaIdFailure = true
                }
                id?.let { it to extension.contentWarning }
            }
        }
        .toMap()
    var animeIdFailure = false
    val animeWarnings = animeExtensionManager.installedExtensionsFlow.value
        .flatMap { extension ->
            extension.sources.mapNotNull { source ->
                val id = runCatching { source.id }.getOrNull()
                if (id == null) {
                    animeIdFailure = true
                }
                id?.let { it to extension.contentWarning }
            }
        }
        .toMap()
    return VerseListTierSnapshot(
        tier = sourcePreferences.mangaContentTier(),
        mangaWarnings = mangaWarnings,
        animeWarnings = animeWarnings,
        mangaReady = mangaExtensionManager.isInitialized.value && !mangaIdFailure,
        animeReady = animeExtensionManager.isInitialized.value && !animeIdFailure,
    )
}

internal fun verseListMangaHidden(
    snapshot: VerseListTierSnapshot,
    sourceId: Long?,
    metadataAdult: Boolean?,
): Boolean {
    val warning = when {
        sourceId == null -> null
        sourceId == LocalMangaSource.ID -> MangaContentWarning.SAFE
        snapshot.mangaWarnings.containsKey(sourceId) -> snapshot.mangaWarnings[sourceId]
        !snapshot.mangaReady -> MangaContentWarning.NSFW
        else -> null
    }
    return UnifiedLibraryLogic.mangaHiddenByTier(
        warning = warning,
        tier = snapshot.tier,
        metadataAdult = metadataAdult,
    )
}

internal fun verseListAnimeHidden(
    snapshot: VerseListTierSnapshot,
    sourceId: Long?,
    metadataAdult: Boolean?,
): Boolean {
    val warning = when {
        sourceId == null -> null
        sourceId == LocalAnimeSource.ID -> MangaContentWarning.SAFE
        snapshot.animeWarnings.containsKey(sourceId) -> snapshot.animeWarnings[sourceId]
        !snapshot.animeReady -> MangaContentWarning.NSFW
        else -> null
    }
    return UnifiedLibraryLogic.animeHiddenByTier(
        warning = warning,
        tier = snapshot.tier,
        metadataAdult = metadataAdult,
    )
}

/**
 * The library manga a list item refers to, by AniList id, or
 * by a title only one library entry carries — never a guess
 * between lookalikes.
 */
internal fun verseListLibraryMangaIdOf(
    item: VerseListItem,
    library: List<Manga>,
): Long? {
    item.anilistId?.takeIf { it > 0 }?.let { anilistId ->
        library.firstOrNull { it.anilistId == anilistId }?.let { return it.id }
    }
    val byTitle = library.filter { it.title.equals(item.title, ignoreCase = true) }
    return byTitle.singleOrNull()?.id
}

/** Anime twin of [verseListLibraryMangaIdOf]. */
internal fun verseListLibraryAnimeIdOf(
    item: VerseListItem,
    library: List<Anime>,
): Long? {
    item.anilistId?.takeIf { it > 0 }?.let { anilistId ->
        library.firstOrNull { it.anilistId == anilistId }?.let { return it.id }
    }
    val byTitle = library.filter { it.title.equals(item.title, ignoreCase = true) }
    return byTitle.singleOrNull()?.id
}

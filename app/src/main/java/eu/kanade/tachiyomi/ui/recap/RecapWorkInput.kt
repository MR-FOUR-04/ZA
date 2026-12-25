package eu.kanade.tachiyomi.ui.recap

import eu.kanade.tachiyomi.ui.entries.anime.AnimeScreenModel
import eu.kanade.tachiyomi.ui.entries.manga.MangaScreenModel
import tachiyomi.domain.ai.VerseRecapChapterRef
import tachiyomi.domain.ai.VerseRecapCharacter
import tachiyomi.domain.ai.VerseRecapLogic
import tachiyomi.domain.entries.manga.model.Manga
import tachiyomi.domain.items.chapter.model.Chapter

/**
 * Everything the recap sheet needs about one work, assembled by the entry
 * point. Evidence fields are raw here; [VerseRecapLogic] caps/filters them
 * to the boundary at request time, so no caller can accidentally send
 * future chapter titles or an uncapped synopsis.
 */
data class RecapWorkInput(
    /** "$sourceId/$mangaId" — same identity the translate registry uses. */
    val workKey: String,
    val mangaId: Long,
    val sourceId: Long,
    val mangaUrl: String,
    val title: String,
    val titleVariants: List<String> = emptyList(),
    /** manga | manhwa | manhua | anime */
    val type: String = "manga",
    /** chapter | episode */
    val boundaryKind: String = "chapter",
    val anilistId: Long? = null,
    /**
     * True only when [anilistId] came from a confidence-3 metadata match.
     * Drives wire identityConfidence="high" (shared-cache eligibility);
     * a tracker-linked id alone does not prove identity to the backend.
     */
    val identityHighConfidence: Boolean = false,
    val synopsis: String? = null,
    val genres: List<String> = emptyList(),
    val characters: List<VerseRecapCharacter> = emptyList(),
    val chapters: List<VerseRecapChapterRef> = emptyList(),
    /**
     * Provider adult flag when identity is proven (confidence 3 only);
     * null = unknown/low-confidence. Fail-closed: below the ALL tier an
     * unknown flag blocks entry and generation until identity resolves
     * to a proven non-adult, and the wire sends isAdult=true.
     */
    val isAdult: Boolean? = null,
    /** True once metadata identity resolution finished (match or not). */
    val identityResolved: Boolean = false,
    /** Boundary the sheet opens at; null = derive from progress. */
    val initialBoundary: Double? = null,
    /** Reader entry: chapter list + metadata still need loading. */
    val needsLoad: Boolean = false,
    /**
     * True only for the reader entry point. The boundary then anchors
     * strictly before the open chapter; an unnumbered open chapter
     * yields NO_PROGRESS instead of falling through to progress.
     */
    val readerEntry: Boolean = false,
    /**
     * Reader entry: RAW number of the open chapter (-1 = unrecognized,
     * null = no chapter). Never pre-filtered: the boundary decision
     * must see the unnumbered case and refuse, not guess.
     */
    val currentChapterNumber: Double? = null,
    /**
     * True when the work's source comes from an extension declared
     * NSFW. An explicit adult signal: it overrides even a proven
     * non-adult metadata flag below the ALL tier.
     */
    val sourceIsNsfw: Boolean = false,
) {
    val progressBoundary: Double?
        get() = VerseRecapLogic.progressBoundary(chapters)

    val readCount: Int
        get() = VerseRecapLogic.readCount(chapters)

    /** Explicit adult genre/source signal, overriding metadata proof. */
    val adultSignal: Boolean
        get() = VerseRecapLogic.hasAdultSignal(genres, sourceIsNsfw)

    /**
     * Wire isAdult value: false only on proven non-adult identity
     * with no adult signal. Unknown identity and signalled works
     * both send true so the server gate agrees with the client.
     */
    val wireIsAdult: Boolean
        get() = isAdult != false || adultSignal

    /** Fail-closed adult gate; see [VerseRecapLogic.adultBlocked]. */
    fun adultBlocked(showAdult: Boolean): Boolean =
        VerseRecapLogic.adultBlocked(isAdult, showAdult, genres, sourceIsNsfw)
}

fun List<Chapter>.toRecapChapterRefs(): List<VerseRecapChapterRef> =
    distinctBy { it.id }.map { chapter ->
        VerseRecapChapterRef(
            number = chapter.chapterNumber,
            title = chapter.name,
            read = chapter.read,
            lastPageRead = chapter.lastPageRead,
        )
    }

/**
 * Detail-page input. Identity claims (AniList id, characters, title
 * variants, adult flag, type) come only from a confidence-3 metadata
 * match, mirroring MangaScreen; synopsis/genres prefer the source's own
 * fields and fall back to provider fill exactly like the hero does.
 */
fun recapInputFromDetail(
    state: MangaScreenModel.State.Success,
    sourceIsNsfw: Boolean = false,
): RecapWorkInput {
    val manga = state.manga
    val metadata = state.metadata
    val identity = metadata?.takeIf { it.matchConfidence == 3 }
    return RecapWorkInput(
        workKey = "${manga.source}/${manga.id}",
        mangaId = manga.id,
        sourceId = manga.source,
        mangaUrl = manga.url,
        title = manga.title,
        titleVariants = identity?.titleVariants.orEmpty()
            .filter { it.isNotBlank() && !it.equals(manga.title, ignoreCase = true) }
            .distinct()
            .take(6),
        type = identity?.type?.name?.lowercase() ?: "manga",
        boundaryKind = "chapter",
        anilistId = identity?.anilistId ?: manga.anilistId,
        identityHighConfidence = identity?.anilistId != null,
        // Provider synopsis only from a confidence-3 identity; a
        // low-confidence neighbor's synopsis could narrate another
        // work (or later arcs). Source synopsis always allowed.
        synopsis = manga.description?.takeIf { it.isNotBlank() } ?: identity?.description,
        // Union, not fallback: an adult tag in either list must reach
        // the gate even when the other list is non-empty and clean.
        genres = (manga.genre.orEmpty() + identity?.genres.orEmpty()).distinct(),
        characters = identity?.characters.orEmpty().mapNotNull { character ->
            character.role?.let { VerseRecapCharacter(name = character.name, role = it) }
        },
        chapters = state.chapters.map { it.chapter }.toRecapChapterRefs(),
        sourceIsNsfw = sourceIsNsfw,
        isAdult = identity?.isAdult,
        identityResolved = state.verseSocialResolved && !state.verseMetadataFailed,
    )
}

/**
 * Reader input: only the manga + open chapter are at hand, so the sheet
 * model loads the chapter list and metadata itself. The boundary opens
 * at the previous chapter — recap can never spoil the open one.
 */
fun recapInputFromReader(
    manga: Manga,
    currentChapter: Chapter?,
    sourceIsNsfw: Boolean = false,
): RecapWorkInput =
    RecapWorkInput(
        workKey = "${manga.source}/${manga.id}",
        mangaId = manga.id,
        sourceId = manga.source,
        mangaUrl = manga.url,
        title = manga.title,
        synopsis = manga.description,
        genres = manga.genre.orEmpty(),
        anilistId = manga.anilistId,
        needsLoad = true,
        readerEntry = true,
        // Raw number, -1 included: filtering it to null here is what
        // used to fall through to furthest-progress boundary.
        currentChapterNumber = currentChapter?.chapterNumber,
        sourceIsNsfw = sourceIsNsfw,
    )

/**
 * Anime detail-page input, mirroring [recapInputFromDetail]: identity
 * claims only from a confidence-3 metadata match, episodes map onto the
 * same boundary math with seen = read. Tier A dialogue does not exist
 * for anime (no translated pages), so evidence is titles + synopsis.
 */
fun recapInputFromAnimeDetail(
    state: AnimeScreenModel.State.Success,
    sourceIsNsfw: Boolean = false,
): RecapWorkInput {
    val anime = state.anime
    val metadata = state.metadata
    val identity = metadata?.takeIf { it.matchConfidence == 3 }
    return RecapWorkInput(
        workKey = "${anime.source}/${anime.id}",
        mangaId = anime.id,
        sourceId = anime.source,
        mangaUrl = anime.url,
        title = anime.title,
        titleVariants = identity?.titleVariants.orEmpty()
            .filter { it.isNotBlank() && !it.equals(anime.title, ignoreCase = true) }
            .distinct()
            .take(6),
        type = "anime",
        boundaryKind = "episode",
        anilistId = identity?.anilistId ?: anime.anilistId,
        identityHighConfidence = identity?.anilistId != null,
        synopsis = anime.description?.takeIf { it.isNotBlank() } ?: identity?.description,
        genres = (anime.genre.orEmpty() + identity?.genres.orEmpty()).distinct(),
        characters = identity?.characters.orEmpty().mapNotNull { character ->
            character.role?.let { VerseRecapCharacter(name = character.name, role = it) }
        },
        chapters = state.episodes.map { item ->
            VerseRecapChapterRef(
                number = item.episode.episodeNumber,
                title = item.episode.name,
                read = item.episode.seen,
                lastPageRead = item.episode.lastSecondSeen,
            )
        }.distinctBy { it.number to it.title },
        sourceIsNsfw = sourceIsNsfw,
        isAdult = identity?.isAdult,
        identityResolved = state.verseSocialResolved && !state.verseMetadataFailed,
    )
}

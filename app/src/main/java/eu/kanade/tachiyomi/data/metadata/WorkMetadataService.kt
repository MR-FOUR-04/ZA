package eu.kanade.tachiyomi.data.metadata

import android.content.Context
import eu.kanade.tachiyomi.network.NetworkHelper
import eu.kanade.tachiyomi.network.POST
import eu.kanade.tachiyomi.network.awaitSuccess
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import logcat.LogPriority
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import tachiyomi.core.common.util.lang.withIOContext
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.work.model.RelatedWork
import tachiyomi.domain.work.model.RelationKind
import tachiyomi.domain.work.model.TitleNormalizer
import tachiyomi.domain.work.model.TrendingWork
import tachiyomi.domain.work.model.WorkCharacter
import tachiyomi.domain.work.model.WorkMetadata
import tachiyomi.domain.work.model.WorkType
import java.io.File
import java.net.URLEncoder
import java.security.MessageDigest

/**
 * Resolves franchise metadata (characters + related works) for details
 * screens from the public AniList GraphQL API, with a Jikan (MyAnimeList)
 * fallback when AniList has no confident match.
 *
 * Responses are cached in memory and on disk (7-day TTL) so details
 * screens never block on the network and AniList's 90 requests/minute
 * budget is respected. HTTP 429 starts a cooldown during which only
 * cached data is served. Every failure degrades to null: the details
 * sections simply stay hidden.
 */
class WorkMetadataService(
    context: Context,
    private val network: NetworkHelper,
    private val json: Json,
) {

    private val cacheDir = File(context.cacheDir, "work_metadata")
    private val memoryCache = mutableMapOf<String, WorkMetadata>()
    private val mutex = Mutex()

    @Volatile
    private var cooldownUntilMs: Long = 0L

    /**
     * Metadata for [title]. When [anilistId] is known (stored on the
     * library entry) it is used directly; otherwise AniList search is
     * validated with [TitleNormalizer] before being trusted.
     */
    suspend fun getMetadata(title: String, isAnime: Boolean, anilistId: Long?): WorkMetadata? {
        val cacheKey = anilistId?.let { "anilist-$it" }
            ?: "search-${if (isAnime) "anime" else "manga"}-${TitleNormalizer.normalize(title)}"
        readCache(cacheKey)?.let { return it }

        val metadata = withIOContext {
            runCatching {
                if (anilistId != null) {
                    fetchAniListById(anilistId)
                } else {
                    fetchAniListSearch(title, isAnime)
                }
            }.onFailure { logcat(LogPriority.WARN, it) { "AniList metadata lookup failed" } }
                .getOrNull()
                ?: runCatching { fetchJikan(title, isAnime) }
                    .onFailure { logcat(LogPriority.WARN, it) { "Jikan metadata lookup failed" } }
                    .getOrNull()
        } ?: return null

        writeCache(cacheKey, metadata)
        metadata.anilistId?.let { writeCache("anilist-$it", metadata) }
        return metadata
    }

    /**
     * Trending anime + manga from AniList for the Home screen. Metadata
     * only: Verse hosts nothing, so opening a trending work searches the
     * user's own sources. Cached for six hours; returns the stale cache
     * (or empty) when AniList is unreachable so Home hides the row.
     */
    suspend fun getTrending(): List<TrendingWork> {
        trendingCache?.let { (fetchedAt, works) ->
            if (System.currentTimeMillis() - fetchedAt < TRENDING_TTL_MS) return works
        }
        val works = withIOContext {
            runCatching { fetchTrending() }
                .onFailure { logcat(LogPriority.WARN, it) { "AniList trending lookup failed" } }
                .getOrNull()
        }
        if (!works.isNullOrEmpty()) {
            trendingCache = System.currentTimeMillis() to works
            return works
        }
        return trendingCache?.second ?: emptyList()
    }

    private var trendingCache: Pair<Long, List<TrendingWork>>? = null

    private suspend fun fetchTrending(): List<TrendingWork> {
        val response = aniListTrendingQuery() ?: return emptyList()
        val anime = response.data?.animePage?.media.orEmpty()
        val manga = response.data?.mangaPage?.media.orEmpty()
        // Interleave by rank so the hero and Top 10 mix both kinds.
        val interleaved = mutableListOf<AniListMedia>()
        val maxSize = maxOf(anime.size, manga.size)
        for (i in 0 until maxSize) {
            manga.getOrNull(i)?.let { interleaved += it }
            anime.getOrNull(i)?.let { interleaved += it }
        }
        return interleaved.mapNotNull { it.toTrendingWork() }
    }

    private suspend fun aniListTrendingQuery(): AniListTrendingResponse? {
        if (System.currentTimeMillis() < cooldownUntilMs) return null
        val payload = json.encodeToString(
            GraphQlRequest(query = TRENDING_QUERY, variables = emptyMap<String, Any>().toJsonObject()),
        )
        val request = POST(ANILIST_URL, body = payload.toRequestBody(JSON_MEDIA_TYPE))
        val response = try {
            network.client.newCall(request).awaitSuccess()
        } catch (e: Exception) {
            val code = (e as? eu.kanade.tachiyomi.network.HttpException)?.code
            if (code == 429) {
                cooldownUntilMs = System.currentTimeMillis() + RATE_LIMIT_COOLDOWN_MS
            }
            throw e
        }
        return response.use { json.decodeFromString<AniListTrendingResponse>(it.body.string()) }
    }

    /**
     * AniList recommendations for a library title ("Because you read X").
     * Resolves the title first, then asks AniList for recommended works.
     */
    suspend fun getRecommendations(title: String, isAnime: Boolean): List<TrendingWork> {
        val metadata = getMetadata(title, isAnime, null) ?: return emptyList()
        val mediaId = metadata.anilistId ?: return emptyList()
        return withIOContext {
            runCatching { fetchRecommendations(mediaId) }
                .onFailure { logcat(LogPriority.WARN, it) { "AniList recommendations lookup failed" } }
                .getOrNull()
                ?: emptyList()
        }
    }

    private suspend fun fetchRecommendations(mediaId: Long): List<TrendingWork> {
        if (System.currentTimeMillis() < cooldownUntilMs) return emptyList()
        val payload = json.encodeToString(
            GraphQlRequest(
                query = RECOMMENDATIONS_QUERY,
                variables = mapOf("id" to mediaId).toJsonObject(),
            ),
        )
        val request = POST(ANILIST_URL, body = payload.toRequestBody(JSON_MEDIA_TYPE))
        val response = network.client.newCall(request).awaitSuccess()
        val parsed = response.use { json.decodeFromString<AniListRecommendationsResponse>(it.body.string()) }
        return parsed.data?.media?.recommendations?.nodes.orEmpty()
            .mapNotNull { it.mediaRecommendation?.toTrendingWork() }
    }

    // AniList

    private suspend fun fetchAniListById(id: Long): WorkMetadata? {
        val response = aniListQuery(MEDIA_BY_ID_QUERY, mapOf("id" to id)) ?: return null
        return response.data?.media?.toMetadata()
    }

    private suspend fun fetchAniListSearch(title: String, isAnime: Boolean): WorkMetadata? {
        val response = aniListQuery(
            MEDIA_SEARCH_QUERY,
            mapOf("search" to title, "type" to if (isAnime) "ANIME" else "MANGA"),
        ) ?: return null
        val media = response.data?.media ?: return null
        val metadata = media.toMetadata()
        // AniList search is fuzzy; only trust it when a title variant matches.
        val score = TitleNormalizer.bestScore(title, metadata.titleVariants)
        return metadata.takeIf { score >= 1 }
    }

    private suspend fun aniListQuery(query: String, variables: Map<String, Any>): AniListResponse? {
        if (System.currentTimeMillis() < cooldownUntilMs) return null
        val payload = json.encodeToString(
            GraphQlRequest(query = query, variables = variables.toJsonObject()),
        )
        val request = POST(ANILIST_URL, body = payload.toRequestBody(JSON_MEDIA_TYPE))
        val response = try {
            network.client.newCall(request).awaitSuccess()
        } catch (e: Exception) {
            val code = (e as? eu.kanade.tachiyomi.network.HttpException)?.code
            if (code == 429) {
                cooldownUntilMs = System.currentTimeMillis() + RATE_LIMIT_COOLDOWN_MS
            }
            throw e
        }
        return response.use { json.decodeFromString<AniListResponse>(it.body.string()) }
    }

    // Jikan fallback

    private suspend fun fetchJikan(title: String, isAnime: Boolean): WorkMetadata? {
        val kind = if (isAnime) "anime" else "manga"
        val query = URLEncoder.encode(title, "UTF-8")
        val search = jikanGet<JikanSearchResponse>("$JIKAN_URL/$kind?q=$query&limit=5") ?: return null
        val candidates = search.data.orEmpty()
        val best = candidates.maxByOrNull { TitleNormalizer.bestScore(title, it.titleVariants()) }
            ?: return null
        if (TitleNormalizer.bestScore(title, best.titleVariants()) < 1) return null

        val malId = best.malId ?: return null
        val characters = jikanGet<JikanCharactersResponse>("$JIKAN_URL/$kind/$malId/characters")
            ?.data.orEmpty()
            .sortedBy { if (it.role == "Main") 0 else 1 }
            .take(MAX_CHARACTERS)
            .map { entry ->
                WorkCharacter(
                    name = entry.character?.name.orEmpty(),
                    imageUrl = entry.character?.images?.jpg?.imageUrl,
                    role = entry.role?.uppercase(),
                )
            }
            .filter { it.name.isNotBlank() }
        val related = jikanGet<JikanRelationsResponse>("$JIKAN_URL/$kind/$malId/relations")
            ?.data.orEmpty()
            .flatMap { group ->
                group.entry.orEmpty().map { entry ->
                    RelatedWork(
                        anilistId = null,
                        malId = entry.malId,
                        title = entry.name.orEmpty(),
                        titleVariants = listOfNotNull(entry.name),
                        type = jikanWorkType(entry.type),
                        format = entry.type,
                        year = null,
                        coverUrl = null,
                        relation = RelationKind.fromAniList(group.relation?.replace(' ', '_')),
                    )
                }
            }
            .filter { it.title.isNotBlank() }

        return WorkMetadata(
            anilistId = null,
            malId = malId,
            title = best.title.orEmpty(),
            titleVariants = best.titleVariants(),
            type = jikanWorkType(best.type),
            format = best.type,
            year = best.year,
            coverUrl = best.images?.jpg?.largeImageUrl ?: best.images?.jpg?.imageUrl,
            characters = characters,
            related = related.sortedBy { RelationKind.displayOrder.indexOf(it.relation) },
        )
    }

    private suspend inline fun <reified T> jikanGet(url: String): T? {
        val response = network.client.newCall(
            okhttp3.Request.Builder().url(url).build(),
        ).awaitSuccess()
        return response.use { json.decodeFromString<T>(it.body.string()) }
    }

    // Cache

    private suspend fun readCache(key: String): WorkMetadata? = mutex.withLock {
        memoryCache[key]?.let { return it }
        val file = cacheFile(key)
        if (!file.exists()) return null
        if (System.currentTimeMillis() - file.lastModified() > CACHE_TTL_MS) return null
        runCatching {
            json.decodeFromString<WorkMetadataDto>(file.readText()).toMetadata()
        }.getOrNull()?.also { memoryCache[key] = it }
    }

    private suspend fun writeCache(key: String, metadata: WorkMetadata) {
        mutex.withLock {
            memoryCache[key] = metadata
            runCatching {
                cacheDir.mkdirs()
                cacheFile(key).writeText(json.encodeToString(WorkMetadataDto.from(metadata)))
            }
        }
    }

    private fun jikanWorkType(type: String?): WorkType = when (type?.lowercase()) {
        "anime" -> WorkType.ANIME
        "manga" -> WorkType.MANGA
        "novel", "light_novel", "one_shot" -> WorkType.NOVEL
        else -> WorkType.OTHER
    }

    private fun cacheFile(key: String): File {
        val hash = MessageDigest.getInstance("SHA-256")
            .digest(key.toByteArray())
            .joinToString("") { "%02x".format(it) }
        return File(cacheDir, "$hash.json")
    }

    private fun Map<String, Any>.toJsonObject(): kotlinx.serialization.json.JsonObject {
        return kotlinx.serialization.json.JsonObject(
            mapValues { (_, value) ->
                when (value) {
                    is Long -> kotlinx.serialization.json.JsonPrimitive(value)
                    is Int -> kotlinx.serialization.json.JsonPrimitive(value)
                    else -> kotlinx.serialization.json.JsonPrimitive(value.toString())
                }
            },
        )
    }

    companion object {
        private const val ANILIST_URL = "https://graphql.anilist.co"
        private const val JIKAN_URL = "https://api.jikan.moe/v4"
        private const val CACHE_TTL_MS = 7L * 24 * 60 * 60 * 1000
        private const val RATE_LIMIT_COOLDOWN_MS = 60_000L
        private const val MAX_CHARACTERS = 12
        private val JSON_MEDIA_TYPE = "application/json".toMediaType()

        private const val MEDIA_FIELDS = """
            id
            idMal
            type
            format
            countryOfOrigin
            startDate { year }
            title { romaji english native }
            synonyms
            coverImage { large }
            characters(sort: ROLE, perPage: 12) {
              edges { role node { id name { full } image { large } } }
            }
            relations {
              edges {
                relationType
                node {
                  id
                  idMal
                  type
                  format
                  countryOfOrigin
                  startDate { year }
                  title { romaji english native }
                  synonyms
                  coverImage { large }
                }
              }
            }
        """

        private const val MEDIA_BY_ID_QUERY = """
            query (${'$'}id: Int) { Media(id: ${'$'}id) { $MEDIA_FIELDS } }
        """

        private const val MEDIA_SEARCH_QUERY = """
            query (${'$'}search: String, ${'$'}type: MediaType) {
              Media(search: ${'$'}search, type: ${'$'}type) { $MEDIA_FIELDS }
            }
        """

        private const val TRENDING_TTL_MS = 6L * 60 * 60 * 1000

        private const val TRENDING_FIELDS = """
            id
            type
            format
            countryOfOrigin
            startDate { year }
            title { romaji english native }
            synonyms
            coverImage { large }
            averageScore
            genres
        """

        private const val TRENDING_QUERY = """
            query {
              animePage: Page(page: 1, perPage: 25) {
                media(sort: TRENDING_DESC, type: ANIME) { $TRENDING_FIELDS }
              }
              mangaPage: Page(page: 1, perPage: 25) {
                media(sort: TRENDING_DESC, type: MANGA) { $TRENDING_FIELDS }
              }
            }
        """

        private const val RECOMMENDATIONS_QUERY = """
            query (${'$'}id: Int) {
              Media(id: ${'$'}id) {
                recommendations(sort: RATING_DESC, perPage: 12) {
                  nodes {
                    mediaRecommendation { $TRENDING_FIELDS }
                  }
                }
              }
            }
        """
    }
}

@Serializable
private data class GraphQlRequest(
    val query: String,
    val variables: kotlinx.serialization.json.JsonObject,
)

@Serializable
private data class AniListResponse(
    val data: AniListData? = null,
)

@Serializable
private data class AniListData(
    @SerialName("Media") val media: AniListMedia? = null,
)

@Serializable
private data class AniListMedia(
    val id: Long? = null,
    val idMal: Long? = null,
    val type: String? = null,
    val format: String? = null,
    val countryOfOrigin: String? = null,
    val startDate: AniListStartDate? = null,
    val title: AniListTitle? = null,
    val synonyms: List<String>? = null,
    val coverImage: AniListCover? = null,
    val characters: AniListCharacters? = null,
    val relations: AniListRelations? = null,
    val averageScore: Int? = null,
    val genres: List<String>? = null,
) {
    fun titleVariants(): List<String> = listOfNotNull(
        title?.english,
        title?.romaji,
        title?.native,
    ) +
        synonyms.orEmpty()

    fun preferredTitle(): String = title?.english ?: title?.romaji ?: title?.native ?: ""

    fun toTrendingWork(): TrendingWork? {
        val mediaId = id ?: return null
        val workTitle = preferredTitle().takeIf { it.isNotEmpty() } ?: return null
        return TrendingWork(
            anilistId = mediaId,
            title = workTitle,
            titleVariants = titleVariants(),
            type = WorkType.fromAniList(type, format, countryOfOrigin),
            format = format,
            year = startDate?.year,
            coverUrl = coverImage?.large,
            averageScore = averageScore,
            genres = genres.orEmpty(),
        )
    }

    fun toMetadata(): WorkMetadata {
        val related = relations?.edges.orEmpty().mapNotNull { edge ->
            val node = edge.node ?: return@mapNotNull null
            val nodeTitle = node.preferredTitle()
            if (nodeTitle.isBlank()) return@mapNotNull null
            RelatedWork(
                anilistId = node.id,
                malId = node.idMal,
                title = nodeTitle,
                titleVariants = node.titleVariants(),
                type = WorkType.fromAniList(node.type, node.format, node.countryOfOrigin),
                format = node.format,
                year = node.startDate?.year,
                coverUrl = node.coverImage?.large,
                relation = RelationKind.fromAniList(edge.relationType),
            )
        }.sortedBy { RelationKind.displayOrder.indexOf(it.relation) }

        return WorkMetadata(
            anilistId = id,
            malId = idMal,
            title = preferredTitle(),
            titleVariants = titleVariants(),
            type = WorkType.fromAniList(type, format, countryOfOrigin),
            format = format,
            year = startDate?.year,
            coverUrl = coverImage?.large,
            characters = characters?.edges.orEmpty().mapNotNull { edge ->
                val node = edge.node ?: return@mapNotNull null
                val name = node.name?.full ?: return@mapNotNull null
                WorkCharacter(
                    name = name,
                    imageUrl = node.image?.large,
                    role = edge.role,
                )
            },
            related = related,
        )
    }
}

@Serializable
private data class AniListStartDate(val year: Int? = null)

@Serializable
private data class AniListTitle(
    val romaji: String? = null,
    val english: String? = null,
    val native: String? = null,
)

@Serializable
private data class AniListCover(val large: String? = null)

@Serializable
private data class AniListCharacters(val edges: List<AniListCharacterEdge>? = null)

@Serializable
private data class AniListCharacterEdge(
    val role: String? = null,
    val node: AniListCharacterNode? = null,
)

@Serializable
private data class AniListCharacterNode(
    val id: Long? = null,
    val name: AniListCharacterName? = null,
    val image: AniListCover? = null,
)

@Serializable
private data class AniListCharacterName(val full: String? = null)

@Serializable
private data class AniListRelations(val edges: List<AniListRelationEdge>? = null)

@Serializable
private data class AniListRelationEdge(
    val relationType: String? = null,
    val node: AniListMedia? = null,
)

@Serializable
private data class JikanSearchResponse(val data: List<JikanMedia>? = null)

@Serializable
private data class JikanMedia(
    @SerialName("mal_id") val malId: Long? = null,
    val title: String? = null,
    @SerialName("title_english") val titleEnglish: String? = null,
    @SerialName("title_japanese") val titleJapanese: String? = null,
    val type: String? = null,
    val year: Int? = null,
    val images: JikanImages? = null,
) {
    fun titleVariants(): List<String> = listOfNotNull(titleEnglish, title, titleJapanese)
}

@Serializable
private data class JikanImages(val jpg: JikanJpg? = null)

@Serializable
private data class JikanJpg(
    @SerialName("image_url") val imageUrl: String? = null,
    @SerialName("large_image_url") val largeImageUrl: String? = null,
)

@Serializable
private data class JikanCharactersResponse(val data: List<JikanCharacterEntry>? = null)

@Serializable
private data class JikanCharacterEntry(
    val character: JikanCharacter? = null,
    val role: String? = null,
)

@Serializable
private data class JikanCharacter(
    val name: String? = null,
    val images: JikanImages? = null,
)

@Serializable
private data class JikanRelationsResponse(val data: List<JikanRelationGroup>? = null)

@Serializable
private data class JikanRelationGroup(
    val relation: String? = null,
    val entry: List<JikanRelationEntry>? = null,
)

@Serializable
private data class JikanRelationEntry(
    @SerialName("mal_id") val malId: Long? = null,
    val type: String? = null,
    val name: String? = null,
)

/** Serializable mirror of [WorkMetadata] for the disk cache. */
@Serializable
private data class WorkMetadataDto(
    val anilistId: Long?,
    val malId: Long?,
    val title: String,
    val titleVariants: List<String>,
    val type: String,
    val format: String?,
    val year: Int?,
    val coverUrl: String?,
    val characters: List<CharacterDto>,
    val related: List<RelatedDto>,
) {
    fun toMetadata(): WorkMetadata = WorkMetadata(
        anilistId = anilistId,
        malId = malId,
        title = title,
        titleVariants = titleVariants,
        type = runCatching { WorkType.valueOf(type) }.getOrDefault(WorkType.OTHER),
        format = format,
        year = year,
        coverUrl = coverUrl,
        characters = characters.map { WorkCharacter(it.name, it.imageUrl, it.role) },
        related = related.map {
            RelatedWork(
                anilistId = it.anilistId,
                malId = it.malId,
                title = it.title,
                titleVariants = it.titleVariants,
                type = runCatching { WorkType.valueOf(it.type) }.getOrDefault(WorkType.OTHER),
                format = it.format,
                year = it.year,
                coverUrl = it.coverUrl,
                relation = runCatching { RelationKind.valueOf(it.relation) }
                    .getOrDefault(RelationKind.OTHER),
            )
        },
    )

    companion object {
        fun from(metadata: WorkMetadata): WorkMetadataDto = WorkMetadataDto(
            anilistId = metadata.anilistId,
            malId = metadata.malId,
            title = metadata.title,
            titleVariants = metadata.titleVariants,
            type = metadata.type.name,
            format = metadata.format,
            year = metadata.year,
            coverUrl = metadata.coverUrl,
            characters = metadata.characters.map { CharacterDto(it.name, it.imageUrl, it.role) },
            related = metadata.related.map {
                RelatedDto(
                    anilistId = it.anilistId,
                    malId = it.malId,
                    title = it.title,
                    titleVariants = it.titleVariants,
                    type = it.type.name,
                    format = it.format,
                    year = it.year,
                    coverUrl = it.coverUrl,
                    relation = it.relation.name,
                )
            },
        )
    }
}

@Serializable
private data class CharacterDto(val name: String, val imageUrl: String?, val role: String?)

@Serializable
private data class RelatedDto(
    val anilistId: Long?,
    val malId: Long?,
    val title: String,
    val titleVariants: List<String>,
    val type: String,
    val format: String?,
    val year: Int?,
    val coverUrl: String?,
    val relation: String,
)

@Serializable
private data class AniListTrendingResponse(
    val data: AniListTrendingData? = null,
)

@Serializable
private data class AniListTrendingData(
    val animePage: AniListPage? = null,
    val mangaPage: AniListPage? = null,
)

@Serializable
private data class AniListPage(
    val media: List<AniListMedia>? = null,
)

@Serializable
private data class AniListRecommendationsResponse(
    val data: AniListRecommendationsData? = null,
)

@Serializable
private data class AniListRecommendationsData(
    @SerialName("Media") val media: AniListRecommendationsMedia? = null,
)

@Serializable
private data class AniListRecommendationsMedia(
    val recommendations: AniListRecommendations? = null,
)

@Serializable
private data class AniListRecommendations(
    val nodes: List<AniListRecommendationNode>? = null,
)

@Serializable
private data class AniListRecommendationNode(
    val mediaRecommendation: AniListMedia? = null,
)

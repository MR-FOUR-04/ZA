package eu.kanade.tachiyomi.data.backup.importer

import eu.kanade.tachiyomi.data.backup.models.Backup
import eu.kanade.tachiyomi.data.backup.models.BackupAnime
import eu.kanade.tachiyomi.data.backup.models.BackupAnimeSource
import eu.kanade.tachiyomi.data.backup.models.BackupAnimeTracking
import eu.kanade.tachiyomi.data.backup.models.BackupCategory
import eu.kanade.tachiyomi.data.backup.models.BackupChapter
import eu.kanade.tachiyomi.data.backup.models.BackupEpisode
import eu.kanade.tachiyomi.data.backup.models.BackupManga
import eu.kanade.tachiyomi.data.backup.models.BackupSource
import eu.kanade.tachiyomi.data.backup.models.BackupTracking
import eu.kanade.tachiyomi.network.NetworkHelper
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.io.IOException

/**
 * Imports a public AniList list by username — no account or token
 * needed, AniList serves public lists anonymously. The result is
 * converted into the same [Backup] shape a Mihon backup decodes
 * to, so preview / matching / merge / report run through one
 * pipeline for both import sources.
 *
 * AniList works have no reading source yet, so they land under a
 * dedicated pseudo-source with their AniList metadata (title,
 * cover, description, genres), their progress preserved twice:
 * as read chapter / seen episode rows (so library progress and a
 * later migration to a real source carry the furthest point) and
 * as an AniList tracker entry. The import report lists them as
 * needs-source with one-tap unified search.
 *
 * MyAnimeList has no equivalent anonymous public-list API in the
 * existing tracker code (its client is OAuth-bound), so MAL
 * username import is intentionally not offered here.
 */
class AniListPublicListClient(
    private val network: NetworkHelper = Injekt.get(),
) {

    sealed interface Result {
        /**
         * [partial] = one of manga/anime failed; the other
         * imported. [partialError] is that side's real error so
         * the UI warning can name it instead of guessing.
         */
        data class Success(
            val backup: Backup,
            val partial: Boolean = false,
            val partialError: AniListFetchError? = null,
        ) : Result
        data object UserNotFound : Result
        data object PrivateList : Result
        data object EmptyList : Result
        data object RateLimited : Result
        data object ServerError : Result
        data object NetworkError : Result
    }

    private class AniListException(val error: AniListFetchError) : Exception()

    private fun AniListFetchError.toResult(): Result = when (this) {
        AniListFetchError.USER_NOT_FOUND -> Result.UserNotFound
        AniListFetchError.PRIVATE_LIST -> Result.PrivateList
        AniListFetchError.RATE_LIMITED -> Result.RateLimited
        AniListFetchError.SERVER -> Result.ServerError
        AniListFetchError.NETWORK -> Result.NetworkError
    }

    suspend fun fetch(username: String): Result = withContext(Dispatchers.IO) {
        val name = username.trim()
        if (name.isEmpty()) return@withContext Result.UserNotFound
        // Manga and anime fetch independently: one side failing
        // (rate limit, server error) must not discard the other.
        val manga = runCatchingCollection(name, "MANGA")
        val anime = runCatchingCollection(name, "ANIME")
        val mangaEntries = manga.getOrNull()
        val animeEntries = anime.getOrNull()
        val combinedError = LibraryImportLogic.combinedAniListError(
            listOfNotNull(manga.exceptionOrNull(), anime.exceptionOrNull())
                .filterIsInstance<AniListException>()
                .map { it.error },
        )
        val backup = toBackup(mangaEntries.orEmpty(), animeEntries.orEmpty())
        when {
            // Nothing arrived and something failed: surface the
            // real error. An empty-but-successful side (say, no
            // manga list) must never mask the other side's
            // private / not-found / rate-limit failure as a plain
            // "empty list".
            backup.backupManga.isEmpty() && backup.backupAnime.isEmpty() &&
                combinedError != null ->
                combinedError.toResult()

            backup.backupManga.isEmpty() && backup.backupAnime.isEmpty() ->
                Result.EmptyList

            else -> Result.Success(
                backup = backup,
                partial = combinedError != null,
                partialError = combinedError,
            )
        }
    }

    private fun runCatchingCollection(
        username: String,
        type: String,
    ): kotlin.Result<List<Entry>> = try {
        kotlin.Result.success(fetchCollection(username, type))
    } catch (e: CancellationException) {
        throw e
    } catch (e: AniListException) {
        kotlin.Result.failure(e)
    } catch (e: IOException) {
        kotlin.Result.failure(AniListException(AniListFetchError.NETWORK))
    } catch (e: Exception) {
        kotlin.Result.failure(AniListException(AniListFetchError.NETWORK))
    }

    private data class Entry(
        val mediaId: Long,
        val title: String,
        val cover: String?,
        val description: String?,
        val genres: List<String>,
        val mediaStatus: String?,
        val total: Int,
        val progress: Int,
        val score: Double,
        val listStatus: String?,
        val customLists: List<String>,
        val siteUrl: String?,
        val fromCustomList: Boolean = false,
    )

    private fun fetchCollection(username: String, type: String): List<Entry> {
        val body = buildJsonObject {
            put("query", QUERY)
            put(
                "variables",
                buildJsonObject {
                    put("userName", username)
                    put("type", type)
                },
            )
        }.toString()
        val request = Request.Builder()
            .url(API_URL)
            .post(body.toRequestBody(JSON_MEDIA_TYPE))
            .header("Accept", "application/json")
            .build()
        network.client.newCall(request).execute().use { response ->
            val text = response.body?.string().orEmpty()
            // Parse the body before judging the HTTP code:
            // AniList answers GraphQL errors (private user, user
            // not found) with HTTP 400 and the real status inside
            // errors[], so short-circuiting on the code first
            // made those cases unreachable and misreported them
            // as network failures.
            val root = runCatching { Json.parseToJsonElement(text).jsonObject }
                .getOrNull()
            val collection = (root?.get("data") as? JsonObject)
                ?.get("MediaListCollection") as? JsonObject
            if (collection != null && response.isSuccessful) {
                return parseCollection(collection)
            }
            val firstError = (root?.get("errors") as? JsonArray)
                ?.firstOrNull() as? JsonObject
            throw AniListException(
                LibraryImportLogic.aniListErrorKind(
                    httpCode = response.code,
                    graphqlStatus = firstError?.get("status")
                        ?.jsonPrimitive?.intOrNull,
                    graphqlMessage = firstError?.get("message")
                        ?.jsonPrimitive?.contentOrNull,
                ),
            )
        }
    }

    private fun parseCollection(collection: JsonObject): List<Entry> {
        val byMediaId = linkedMapOf<Long, Entry>()
        val lists = (collection["lists"] as? JsonArray).orEmpty()
        for (listElement in lists) {
            val list = listElement.jsonObject
            val listName = list["name"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val isCustom = list["isCustomList"]?.jsonPrimitive?.contentOrNull == "true"
            val entries = (list["entries"] as? JsonArray).orEmpty()
            for (entryElement in entries) {
                val entry = entryElement.jsonObject
                val media = entry["media"]?.jsonObject ?: continue
                val mediaId = media["id"]?.jsonPrimitive?.longOrNull ?: continue
                val titleObj = media["title"]?.jsonObject
                val title = listOf("english", "romaji", "native")
                    .firstNotNullOfOrNull {
                        titleObj?.get(it)?.jsonPrimitive?.contentOrNull?.takeIf(String::isNotBlank)
                    } ?: continue
                val parsed = Entry(
                    mediaId = mediaId,
                    title = title,
                    cover = media["coverImage"]?.jsonObject?.let {
                        it["extraLarge"]?.jsonPrimitive?.contentOrNull
                            ?: it["large"]?.jsonPrimitive?.contentOrNull
                    },
                    description = media["description"]?.jsonPrimitive?.contentOrNull
                        ?.replace(BR_TAG, "\n")
                        ?.replace(HTML_TAG, "")
                        ?.let { LibraryImportLogic.decodeHtmlEntities(it) }
                        ?.trim()?.takeIf(String::isNotEmpty),
                    genres = (media["genres"] as? JsonArray).orEmpty()
                        .mapNotNull { it.jsonPrimitive.contentOrNull },
                    mediaStatus = media["status"]?.jsonPrimitive?.contentOrNull,
                    total = media["chapters"]?.jsonPrimitive?.intOrNull
                        ?: media["episodes"]?.jsonPrimitive?.intOrNull ?: 0,
                    progress = entry["progress"]?.jsonPrimitive?.intOrNull ?: 0,
                    score = entry["score"]?.jsonPrimitive?.contentOrNull
                        ?.toDoubleOrNull() ?: 0.0,
                    listStatus = entry["status"]?.jsonPrimitive?.contentOrNull,
                    customLists = if (isCustom && listName.isNotBlank()) {
                        listOf(listName)
                    } else {
                        emptyList()
                    },
                    fromCustomList = isCustom,
                    siteUrl = media["siteUrl"]?.jsonPrimitive?.contentOrNull,
                )
                val existing = byMediaId[mediaId]
                byMediaId[mediaId] = if (existing == null) {
                    parsed
                } else {
                    // Same work in a status list and custom lists:
                    // the status-list entry owns status/progress,
                    // custom lists only contribute their names.
                    val base = if (existing.fromCustomList && !parsed.fromCustomList) {
                        parsed
                    } else {
                        existing
                    }
                    base.copy(
                        progress = maxOf(existing.progress, parsed.progress),
                        score = maxOf(existing.score, parsed.score),
                        customLists = (existing.customLists + parsed.customLists).distinct(),
                        fromCustomList = existing.fromCustomList && parsed.fromCustomList,
                    )
                }
            }
        }
        return byMediaId.values.toList()
    }

    private fun toBackup(mangaEntries: List<Entry>, animeEntries: List<Entry>): Backup {
        val mangaCategories = categoriesOf(mangaEntries)
        val animeCategories = categoriesOf(animeEntries)
        return Backup(
            backupManga = mangaEntries.map { entry ->
                BackupManga(
                    source = ANILIST_SOURCE_ID,
                    url = "anilist:${entry.mediaId}",
                    title = entry.title,
                    description = entry.description,
                    genre = entry.genres,
                    status = mediaStatusCode(entry.mediaStatus),
                    thumbnailUrl = entry.cover,
                    dateAdded = System.currentTimeMillis(),
                    chapters = progressChapters(entry),
                    categories = categoryOrderRefs(entry, mangaCategories),
                    tracking = listOf(
                        BackupTracking(
                            syncId = ANILIST_TRACKER_ID,
                            libraryId = 0,
                            trackingUrl = entry.siteUrl.orEmpty(),
                            title = entry.title,
                            lastChapterRead = effectiveProgress(entry).toFloat(),
                            totalChapters = entry.total,
                            score = entry.score.toFloat(),
                            status = LibraryImportLogic.aniListStatusCode(
                                ImportWorkKind.MANGA,
                                entry.listStatus,
                            ),
                            mediaId = entry.mediaId,
                        ),
                    ),
                    favorite = true,
                )
            },
            backupCategories = mangaCategories,
            backupSources = listOf(BackupSource(name = "AniList", sourceId = ANILIST_SOURCE_ID)),
            backupAnime = animeEntries.map { entry ->
                BackupAnime(
                    source = ANILIST_SOURCE_ID,
                    url = "anilist:${entry.mediaId}",
                    title = entry.title,
                    description = entry.description,
                    genre = entry.genres,
                    status = mediaStatusCode(entry.mediaStatus),
                    thumbnailUrl = entry.cover,
                    dateAdded = System.currentTimeMillis(),
                    episodes = progressEpisodes(entry),
                    categories = categoryOrderRefs(entry, animeCategories),
                    tracking = listOf(
                        BackupAnimeTracking(
                            syncId = ANILIST_TRACKER_ID,
                            libraryId = 0,
                            trackingUrl = entry.siteUrl.orEmpty(),
                            title = entry.title,
                            lastEpisodeSeen = effectiveProgress(entry).toFloat(),
                            totalEpisodes = entry.total,
                            score = entry.score.toFloat(),
                            status = LibraryImportLogic.aniListStatusCode(
                                ImportWorkKind.ANIME,
                                entry.listStatus,
                            ),
                            mediaId = entry.mediaId,
                        ),
                    ),
                    favorite = true,
                )
            },
            backupAnimeCategories = animeCategories,
            backupAnimeSources = listOf(
                BackupAnimeSource(name = "AniList", sourceId = ANILIST_SOURCE_ID),
            ),
            isLegacy = false,
        )
    }

    private fun categoriesOf(entries: List<Entry>): List<BackupCategory> =
        entries.flatMap { it.customLists }
            .distinct()
            .mapIndexed { index, name ->
                BackupCategory(name = name, order = index.toLong(), id = index + 1L)
            }

    /**
     * Backup category references are ORDER values, not ids — the
     * restorers resolve `manga.categories` against
     * `backupCategories.associateBy { it.order }`.
     */
    private fun categoryOrderRefs(
        entry: Entry,
        categories: List<BackupCategory>,
    ): List<Long> = categories.filter { it.name in entry.customLists }.map { it.order }

    private fun effectiveProgress(entry: Entry): Int =
        LibraryImportLogic.effectiveAniListProgress(entry.listStatus, entry.progress, entry.total)

    private fun progressChapters(entry: Entry): List<BackupChapter> =
        (1..effectiveProgress(entry).coerceIn(0, MAX_PROGRESS_ROWS)).map { number ->
            BackupChapter(
                url = "anilist-import://${entry.mediaId}/chapter/$number",
                name = "Chapter $number",
                read = true,
                chapterNumber = number.toFloat(),
                sourceOrder = number.toLong(),
            )
        }

    private fun progressEpisodes(entry: Entry): List<BackupEpisode> =
        (1..effectiveProgress(entry).coerceIn(0, MAX_PROGRESS_ROWS)).map { number ->
            BackupEpisode(
                url = "anilist-import://${entry.mediaId}/episode/$number",
                name = "Episode $number",
                seen = true,
                episodeNumber = number.toFloat(),
                sourceOrder = number.toLong(),
            )
        }

    private fun mediaStatusCode(status: String?): Int = when (status) {
        "RELEASING" -> 1

        // ONGOING
        "FINISHED" -> 2

        // COMPLETED
        "CANCELLED" -> 5

        "HIATUS" -> 6

        // ON_HIATUS
        else -> 0 // UNKNOWN / NOT_YET_RELEASED
    }

    companion object {
        /** Pseudo-source for AniList-imported works awaiting a real source. */
        const val ANILIST_SOURCE_ID = -987_654_321L
        private const val ANILIST_TRACKER_ID = 2 // TrackerManager.ANILIST
        private const val MAX_PROGRESS_ROWS = 2000
        private const val API_URL = "https://graphql.anilist.co"
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        private val HTML_TAG = Regex("<[^>]+>")
        private val BR_TAG = Regex("<br\\s*/?>", RegexOption.IGNORE_CASE)

        private const val QUERY = """
            query (${'$'}userName: String, ${'$'}type: MediaType) {
              MediaListCollection(userName: ${'$'}userName, type: ${'$'}type) {
                lists {
                  name
                  isCustomList
                  entries {
                    status
                    progress
                    score(format: POINT_100)
                    media {
                      id
                      title { romaji english native }
                      coverImage { extraLarge large }
                      description(asHtml: false)
                      genres
                      status
                      chapters
                      episodes
                      siteUrl
                    }
                  }
                }
              }
            }
        """
    }
}

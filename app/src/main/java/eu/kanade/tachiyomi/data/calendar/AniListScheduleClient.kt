package eu.kanade.tachiyomi.data.calendar

import eu.kanade.tachiyomi.network.AniListPacingTag
import eu.kanade.tachiyomi.network.AniListRateBudget
import eu.kanade.tachiyomi.network.NetworkHelper
import eu.kanade.tachiyomi.network.POST
import eu.kanade.tachiyomi.network.jsonMime
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.RequestBody.Companion.toRequestBody
import tachiyomi.domain.calendar.AiringEntry
import tachiyomi.domain.work.AdultPolicy
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

/**
 * Batched AniList airing schedules: one GraphQL call per 50 ids
 * instead of one per work. Only future episodes are requested
 * (`notYetAired`), which is the part of AniList's schedule that is
 * present and accurate. A 429 waits the server's bounded
 * Retry-After and retries once when the wait is short; otherwise
 * the caller keeps rendering its cache. Airing data is decoration
 * next to the library itself, so every failure is a null result,
 * never a crash and never a guessed date.
 */
class AniListScheduleClient(
    private val network: NetworkHelper = Injekt.get(),
) {

    /**
     * Schedules for [anilistIds], keyed by AniList id. Ids AniList
     * does not return (deleted, wrong type) are simply absent.
     * Returns null when any chunk failed, so the caller can keep
     * the previous cache instead of replacing it with a partial
     * picture that would drop works from the calendar.
     */
    suspend fun fetchSchedules(anilistIds: Collection<Long>): Map<Long, List<AiringEntry>>? {
        val ids = anilistIds.filter { it > 0L }.distinct()
        if (ids.isEmpty()) return emptyMap()
        val result = mutableMapOf<Long, List<AiringEntry>>()
        for (chunk in ids.chunked(CHUNK_SIZE)) {
            val entries = fetchChunk(chunk) ?: return null
            result += entries
        }
        return result
    }

    private suspend fun fetchChunk(ids: List<Long>): Map<Long, List<AiringEntry>>? {
        val body = buildJsonObject {
            put("query", QUERY)
            putJsonObject("variables") {
                putJsonArray("ids") { ids.forEach { add(JsonPrimitive(it)) } }
            }
        }.toString()
        var attempt = 0
        while (true) {
            val request = POST(
                ANILIST_GRAPHQL,
                body = body.toRequestBody(jsonMime),
            ).newBuilder()
                .tag(AniListPacingTag::class.java, AniListPacingTag(MAX_PACING_WAIT_MS))
                .build()
            val response = try {
                network.client.newCall(request).execute()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                return null
            }
            val headers = response.headers
            val code = response.code
            val text = try {
                response.use { it.body.string() }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                return null
            }
            if (code == 429) {
                val retryMs = AniListRateBudget.retryAfterMs(headers)
                if (attempt >= 1 || retryMs > MAX_RETRY_WAIT_MS) return null
                attempt++
                delay(retryMs)
                continue
            }
            if (code !in 200..299) return null
            return parse(text)
        }
    }

    private fun parse(text: String): Map<Long, List<AiringEntry>>? {
        val root = try {
            Json.parseToJsonElement(text).jsonObject
        } catch (_: Exception) {
            return null
        }
        // GraphQL errors arrive with HTTP 200, sometimes beside
        // partial data. Any error is a failure: accepting the
        // partial picture would negative-cache the ids AniList
        // failed on as "no future episodes" for the whole TTL and
        // drop those works from the calendar.
        val errors = root["errors"]
        if (errors != null && (errors !is JsonArray || errors.isNotEmpty())) {
            return null
        }
        val media = root["data"]?.jsonObject
            ?.get("Page")?.jsonObject
            ?.get("media") as? JsonArray ?: return null
        val result = mutableMapOf<Long, List<AiringEntry>>()
        for (element in media) {
            val work = element.jsonObject
            val id = work["id"]?.jsonPrimitive?.longOrNull ?: continue
            val status = work["status"]?.jsonPrimitive?.contentOrNull
            if (status == "FINISHED" || status == "CANCELLED") {
                result[id] = emptyList()
                continue
            }
            // AniList isAdult alone never hides a work (owner
            // policy: mature/+18 stays visible); genres plus
            // forbidden tags (Boys' Love / Girls' Love ride as
            // tags, not genres) carry the forbidden evidence.
            val isAdult = work["isAdult"]?.jsonPrimitive?.booleanOrNull
            val tagNames = (work["tags"] as? JsonArray)
                ?.mapNotNull { it.jsonObject["name"]?.jsonPrimitive?.contentOrNull }
                .orEmpty()
                .filter { AdultPolicy.hasExplicitTag(listOf(it)) }
            val genres = (
                (work["genres"] as? JsonArray)
                    ?.mapNotNull { it.jsonPrimitive.contentOrNull }
                    .orEmpty() + tagNames
                ).distinct()
            val nodes = work["airingSchedule"]?.jsonObject
                ?.get("nodes") as? JsonArray ?: JsonArray(emptyList())
            result[id] = nodes.mapNotNull { node ->
                val obj = node.jsonObject
                val episode = obj["episode"]?.jsonPrimitive?.intOrNull ?: return@mapNotNull null
                val airingAt = obj["airingAt"]?.jsonPrimitive?.longOrNull
                    ?: return@mapNotNull null
                AiringEntry(
                    anilistId = id,
                    episode = episode,
                    airingAtSec = airingAt,
                    isAdult = isAdult,
                    genres = genres,
                )
            }.sortedBy { it.airingAtSec }
        }
        return result
    }

    private companion object {
        const val ANILIST_GRAPHQL = "https://graphql.anilist.co"
        const val CHUNK_SIZE = 50
        const val MAX_PACING_WAIT_MS = 10_000L
        const val MAX_RETRY_WAIT_MS = 10_000L

        // 8 future episodes cover roughly two months of a weekly
        // show; the calendar shows a week plus coming-up, and the
        // cache refreshes every 12 hours.
        val QUERY = """
            query (${'$'}ids: [Int]) {
              Page(perPage: 50) {
                media(id_in: ${'$'}ids, type: ANIME) {
                  id
                  status
                  isAdult
                  genres
                  tags { name }
                  airingSchedule(notYetAired: true, perPage: 8) {
                    nodes {
                      episode
                      airingAt
                    }
                  }
                }
              }
            }
        """.trimIndent()
    }
}

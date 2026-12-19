package eu.kanade.tachiyomi.ui.player.utils

import eu.kanade.tachiyomi.animesource.model.ChapterType
import eu.kanade.tachiyomi.animesource.model.TimeStamp
import eu.kanade.tachiyomi.network.AniListPacingTag
import eu.kanade.tachiyomi.network.AniListRateBudget
import eu.kanade.tachiyomi.network.GET
import eu.kanade.tachiyomi.network.NetworkHelper
import eu.kanade.tachiyomi.network.POST
import eu.kanade.tachiyomi.network.jsonMime
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.RequestBody.Companion.toRequestBody
import uy.kohesive.injekt.injectLazy

class AniSkipApi {

    // The AniList id lookup paces through the shared app-wide
    // AniList budget on NetworkHelper's shared client, like
    // every other AniList call path; the pacing interceptor
    // ignores non-AniList hosts (api.aniskip.com).
    private val networkHelper: NetworkHelper by injectLazy()
    private val client get() = networkHelper.client
    private val json: Json by injectLazy()

    // credits: https://github.com/saikou-app/saikou/blob/main/app/src/main/java/ani/saikou/others/AniSkip.kt
    fun getResult(malId: Int, episodeNumber: Int, episodeLength: Long): List<TimeStamp>? {
        val url =
            "https://api.aniskip.com/v2/skip-times/$malId/$episodeNumber?types[]=ed" +
                "&types[]=mixed-ed&types[]=mixed-op&types[]=op&types[]=recap&episodeLength=$episodeLength"
        return try {
            val a = client.newCall(GET(url)).execute().body.string()
            val res = json.decodeFromString<AniSkipResponse>(a)
            if (res.found) {
                res.results?.map {
                    TimeStamp(
                        start = it.interval.startTime,
                        end = it.interval.endTime,
                        name = it.skipType.getString(),
                        type = it.skipType.toChapterType(),
                    )
                }
            } else {
                null
            }
        } catch (_: Exception) {
            null
        }
    }

    fun getMalIdFromAL(id: Long): Long {
        val query = """
                query{
                Media(id:$id){idMal}
                }
        """.trimMargin()
        // One bounded 429 retry: wait the server's Retry-After
        // (or X-RateLimit-Reset, via the shared budget helper)
        // when it is short; a long timeout fails fast to 0
        // instead of stalling playback setup. This runs inside
        // runBlocking on the mpv event path, so the whole
        // worst case — pacing 10 s + retry sleep 10 s +
        // pacing 10 s + two executes — stays near 25 s.
        val request = POST(
            "https://graphql.anilist.co",
            body = buildJsonObject { put("query", query) }.toString()
                .toRequestBody(jsonMime),
        ).newBuilder()
            .tag(AniListPacingTag::class.java, AniListPacingTag(MAX_PACING_WAIT_MS))
            .build()
        var attempt = 0
        while (true) {
            val response = try {
                client.newCall(request).execute()
            } catch (_: Exception) {
                return 0
            }
            val headers = response.headers
            val isRateLimited = response.code == 429
            val body = response.use { it.body.string() }
            if (!isRateLimited) {
                return body.substringAfter("idMal\":").substringBefore("}")
                    .toLongOrNull() ?: 0
            }
            val retryMs = AniListRateBudget.retryAfterMs(headers)
            if (attempt >= 1 || retryMs > MAX_RETRY_WAIT_MS) return 0
            attempt++
            try {
                Thread.sleep(retryMs)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                return 0
            }
        }
    }

    private companion object {
        // Playback setup is latency-sensitive: queue only briefly.
        const val MAX_PACING_WAIT_MS = 10_000L

        // Longest Retry-After waited out for the single retry.
        const val MAX_RETRY_WAIT_MS = 10_000L
    }
}

@Serializable
data class AniSkipResponse(
    val found: Boolean,
    val results: List<Stamp>?,
)

@Serializable
data class Stamp(
    val interval: AniSkipInterval,
    val skipType: SkipType,
)

@Serializable
enum class SkipType {
    @SerialName("op")
    OP,

    @SerialName("ed")
    ED,

    @SerialName("recap")
    RECAP,

    @SerialName("mixed-op")
    MIXED_OP, ;

    fun getString(): String {
        return when (this) {
            OP -> "Opening"
            ED -> "Ending"
            RECAP -> "Recap"
            MIXED_OP -> "Mixed-op"
        }
    }

    fun toChapterType(): ChapterType {
        return when (this) {
            OP -> ChapterType.Opening
            ED -> ChapterType.Ending
            RECAP -> ChapterType.Recap
            MIXED_OP -> ChapterType.MixedOp
        }
    }
}

@Serializable
data class AniSkipInterval(
    val startTime: Double,
    val endTime: Double,
)

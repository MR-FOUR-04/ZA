package eu.kanade.tachiyomi.util
import eu.kanade.tachiyomi.animesource.model.SAnime
import eu.kanade.tachiyomi.data.track.anilist.Anilist
import eu.kanade.tachiyomi.data.track.myanimelist.MyAnimeList
import eu.kanade.tachiyomi.data.track.simkl.Simkl
import eu.kanade.tachiyomi.network.AniListPacingTag
import eu.kanade.tachiyomi.network.AniListRateBudget
import eu.kanade.tachiyomi.network.GET
import eu.kanade.tachiyomi.network.NetworkHelper
import eu.kanade.tachiyomi.network.POST
import eu.kanade.tachiyomi.network.jsonMime
import eu.kanade.tachiyomi.ui.entries.anime.track.AnimeTrackItem
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.RequestBody.Companion.toRequestBody
import tachiyomi.core.common.util.lang.withIOContext
import tachiyomi.domain.entries.anime.model.Anime
import uy.kohesive.injekt.injectLazy
import java.time.OffsetDateTime
import java.util.Calendar

class AniChartApi {

    // AniList lookups pace through the shared app-wide AniList
    // budget on NetworkHelper's shared client; the pacing
    // interceptor ignores other hosts (Simkl).
    private val networkHelper: NetworkHelper by injectLazy()
    private val client get() = networkHelper.client

    /**
     * One AniList GraphQL POST returning the raw body, or null
     * on failure. A 429 waits the server's bounded
     * `Retry-After` (or `X-RateLimit-Reset`, via the shared
     * budget helper) and retries once when the wait is short;
     * airing data is decoration, so a long timeout fails fast
     * to the stored values instead of stalling the screen.
     * Runs on an IO thread (callers wrap in withIOContext).
     */
    private fun anilistQueryBody(query: String): String? {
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
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                return null
            }
            val headers = response.headers
            val isRateLimited = response.code == 429
            // Read the body inside the try: a mid-body reset
            // throws from string(), not from execute().
            val body = try {
                response.use { it.body.string() }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                return null
            }
            if (!isRateLimited) return body
            val retryMs = AniListRateBudget.retryAfterMs(headers)
            if (attempt >= 1 || retryMs > MAX_RETRY_WAIT_MS) return null
            attempt++
            try {
                Thread.sleep(retryMs)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                return null
            }
        }
    }

    internal suspend fun loadAiringTime(
        anime: Anime,
        trackItems: List<AnimeTrackItem>,
        manualFetch: Boolean,
    ): Pair<Int, Long> {
        var airingEpisodeData = Pair(anime.nextEpisodeToAir, anime.nextEpisodeAiringAt)
        if (anime.status == SAnime.COMPLETED.toLong() && !manualFetch) return airingEpisodeData

        return withIOContext {
            // Airing data is best-effort decoration: any network or
            // parse failure keeps the stored values instead of
            // escaping into the caller's launch and crashing.
            try {
                val matchingTrackItem = trackItems.firstOrNull {
                    (it.tracker is Anilist && it.track != null) ||
                        (it.tracker is MyAnimeList && it.track != null) ||
                        (it.tracker is Simkl && it.track != null)
                } ?: return@withIOContext Pair(1, 0L)

                matchingTrackItem.let { item ->
                    item.track!!.let {
                        airingEpisodeData = when (item.tracker) {
                            is Anilist -> getAnilistAiringEpisodeData(it.remoteId)
                            is MyAnimeList -> getAnilistAiringEpisodeData(getAlIdFromMal(it.remoteId))
                            is Simkl -> getSimklAiringEpisodeData(it.remoteId)
                            else -> Pair(1, 0L)
                        }
                    }
                }
                airingEpisodeData
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                airingEpisodeData
            }
        }
    }

    private suspend fun getAlIdFromMal(idMal: Long): Long {
        return withIOContext {
            val query = """
                query {
                    Media(idMal:$idMal,type: ANIME) {
                        id
                    }
                }
            """.trimMargin()

            val body = anilistQueryBody(query) ?: return@withIOContext 0L
            return@withIOContext body.substringAfter("id\":")
                .substringBefore("}")
                .toLongOrNull() ?: 0L
        }
    }

    private suspend fun getAnilistAiringEpisodeData(id: Long): Pair<Int, Long> {
        return withIOContext {
            val query = """
                query {
                    Media(id:$id) {
                        nextAiringEpisode {
                            episode
                            airingAt
                        }
                    }
                }
            """.trimMargin()
            val data = anilistQueryBody(query) ?: return@withIOContext Pair(1, 0L)
            val episodeNumber = data.substringAfter("episode\":").substringBefore(",").toIntOrNull() ?: 1
            val airingAt = data.substringAfter("airingAt\":").substringBefore("}").toLongOrNull() ?: 0L

            return@withIOContext Pair(episodeNumber, airingAt)
        }
    }

    private suspend fun getSimklAiringEpisodeData(id: Long): Pair<Int, Long> {
        var episodeNumber = 1
        var airingAt = 0L
        return withIOContext {
            val calendarTypes = listOf("anime", "tv", "movie_release")
            calendarTypes.forEach {
                val body = try {
                    client.newCall(GET("https://data.simkl.in/calendar/$it.json")).execute()
                        .use { response -> response.body.string() }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    return@withIOContext Pair(1, 0L)
                }

                val data = removeAiredSimkl(body)

                val malId = data.substringAfter("\"simkl_id\":$id,", "").substringAfter(
                    "\"mal\":\"",
                ).substringBefore("\"").toLongOrNull() ?: 0L
                if (malId != 0L) {
                    return@withIOContext getAnilistAiringEpisodeData(
                        getAlIdFromMal(malId),
                    )
                }

                val epNum = data.substringAfter("\"simkl_id\":$id,", "").substringBefore("\"}}").substringAfterLast(
                    "\"episode\":",
                )
                episodeNumber = epNum.substringBefore(",").toIntOrNull() ?: episodeNumber

                val date = data.substringBefore("\"simkl_id\":$id,", "").substringAfterLast(
                    "\"date\":\"",
                ).substringBefore("\"")
                airingAt = if (date.isNotBlank()) toUnixTimestamp(date) else airingAt

                if (airingAt != 0L) return@withIOContext Pair(episodeNumber, airingAt)
            }
            return@withIOContext Pair(episodeNumber, airingAt)
        }
    }

    private fun removeAiredSimkl(body: String): String {
        val currentTimeInMillis = Calendar.getInstance().timeInMillis
        val index = body.split("\"date\":\"").drop(1).indexOfFirst {
            val date = it.substringBefore("\"")
            val time = if (date.isNotBlank()) toUnixTimestamp(date) else 0L
            time.times(1000) > currentTimeInMillis
        }
        return if (index >= 0) body.substring(index) else ""
    }

    private companion object {
        // Airing lookups are best-effort: queue only briefly.
        const val MAX_PACING_WAIT_MS = 10_000L

        // Longest Retry-After waited out for the single retry.
        const val MAX_RETRY_WAIT_MS = 10_000L
    }

    private fun toUnixTimestamp(dateFormat: String): Long {
        // A single non-ISO-offset date anywhere in the Simkl
        // calendar must not abort the whole lookup.
        return runCatching { OffsetDateTime.parse(dateFormat).toInstant().epochSecond }
            .getOrDefault(0L)
    }
}

package eu.kanade.tachiyomi.ui.home

import androidx.compose.runtime.Immutable
import eu.kanade.tachiyomi.network.NetworkHelper
import eu.kanade.tachiyomi.network.await
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import mihon.domain.extension.manga.model.MangaContentTier
import okhttp3.Request

/**
 * One Asgard Verse pick, served from the official site so the
 * owner can change the recommendations tab without an app update.
 *
 * Server format (https://asgardverse.com/recommendations.json):
 * {"items":[{"title":"...","cover":"https://...","query":"...","type":"manhwa"}]}
 *
 * An item may carry "adult": true to mark a literally
 * explicit (hentai/pornographic) pick: it shows only at the
 * ALL content tier. Absent or false means allowed at every
 * tier — mature/ecchi/18+-rated picks stay unmarked and
 * visible below ALL (owner policy 2026-12-25).
 *
 * [query] is what tapping the pick searches in the user's own
 * sources (unified search); it falls back to [title] when absent.
 */
@Immutable
data class HomeRecommendation(
    val title: String,
    val coverUrl: String?,
    val query: String,
    /** Raw server type ("anime"/"manga"/"manhwa"/"manhua"/"novel"), if set. */
    val type: String? = null,
    /** Server-marked explicit pick; hidden below the ALL tier. */
    val adult: Boolean = false,
)

/**
 * Picks visible at [tier]: explicit-marked picks leave below
 * ALL, everything else (including unmarked mature picks)
 * stays. Applied at publish and on every tier change, so
 * the cached server list itself is never trimmed.
 */
fun List<HomeRecommendation>.visibleAtTier(
    tier: MangaContentTier,
): List<HomeRecommendation> {
    if (tier == MangaContentTier.ALL) return this
    return filter { !it.adult }
}

private const val RECOMMENDATIONS_URL = "https://asgardverse.com/recommendations.json"

/**
 * Fetches and parses the picks. Any failure (network, HTTP error,
 * malformed JSON) returns an empty list — the caller keeps its
 * last good cache and the tab shows an elegant empty state,
 * never a crash.
 */
suspend fun fetchHomeRecommendations(
    network: NetworkHelper,
    json: Json,
): List<HomeRecommendation> {
    val request = Request.Builder()
        .url(RECOMMENDATIONS_URL)
        .header("Accept", "application/json")
        .build()
    val body = network.client.newCall(request).await().use { response ->
        if (!response.isSuccessful) return emptyList()
        response.body.string()
    }
    return parseHomeRecommendations(json, body)
}

private fun parseHomeRecommendations(
    json: Json,
    body: String,
): List<HomeRecommendation> {
    val root = runCatching { json.parseToJsonElement(body) }.getOrNull() as? JsonObject
        ?: return emptyList()
    val items = root["items"] as? JsonArray ?: return emptyList()
    return items.mapNotNull { element ->
        val item = element as? JsonObject ?: return@mapNotNull null
        fun field(name: String): String? =
            (item[name] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
        val title = field("title") ?: return@mapNotNull null
        // Optional explicit mark: JSON boolean true (a
        // string "true" is accepted too, so a hand-edited
        // server file cannot silently unmark a pick).
        val adult = (item["adult"] as? JsonPrimitive)?.let { primitive ->
            primitive.booleanOrNull ?: primitive.contentOrNull
                ?.trim()
                ?.equals("true", ignoreCase = true)
        } ?: false
        HomeRecommendation(
            title = title,
            coverUrl = field("cover"),
            query = field("query") ?: title,
            type = field("type")?.lowercase(),
            adult = adult,
        )
    }.distinctBy { it.title.lowercase() }
}

package eu.kanade.tachiyomi.data.calendar

import android.app.Application
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.add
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
import tachiyomi.domain.calendar.AiringEntry
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.io.File

/**
 * Local cache of AniList airing schedules, keyed by AniList id.
 * The calendar renders the cache instantly and refreshes in the
 * background when it is older than [TTL_MS]; a failed refresh
 * keeps the stale copy and says so, instead of blanking the
 * calendar. App-private file only: library contents never leave
 * the device for this feature.
 *
 * Negative caching: every fetched id records its fetch time in
 * `fetchedAtById`, including ids AniList returned with no future
 * episodes (finished shows, wrong ids). Without that, an empty
 * schedule looked "missing" forever and every calendar load
 * refetched the whole library. An id is only missing when it was
 * never fetched or its fetch time is past the TTL.
 */
class AiringScheduleRepository(
    private val client: AniListScheduleClient = AniListScheduleClient(),
    private val app: Application = Injekt.get(),
) {

    data class Snapshot(
        val schedules: Map<Long, List<AiringEntry>>,
        val fetchedAtMs: Long,
        /** True when the cache is past its TTL or a refresh failed. */
        val stale: Boolean,
        /** Per-id fetch times; empty schedules are cached too. */
        val fetchedAtById: Map<Long, Long> = emptyMap(),
    )

    private val cacheFile: File
        get() = File(app.filesDir, "calendar/airing-cache.json")

    /** Cached schedules without any network call. */
    suspend fun cached(): Snapshot = withContext(Dispatchers.IO) {
        val snapshot = readCache()
        snapshot.copy(stale = isStale(snapshot.fetchedAtMs))
    }

    /**
     * Schedules for [anilistIds]: cache when every id was fetched
     * within the TTL (empty schedules included), otherwise one
     * batched refresh of just the missing/expired ids. [force]
     * bypasses the TTL for all requested ids (pull-to-refresh /
     * worker sweep). On refresh failure the stale cache is
     * returned with [Snapshot.stale] set.
     */
    suspend fun schedules(
        anilistIds: Collection<Long>,
        force: Boolean = false,
    ): Snapshot = withContext(Dispatchers.IO) {
        // Screen and worker each build their own repository; the
        // shared lock keeps their read-modify-write cycles from
        // clobbering each other's cache file.
        cacheMutex.withLock {
            val ids = anilistIds.filter { it > 0L }.distinct()
            val snapshot = readCache()
            if (ids.isEmpty()) {
                return@withLock snapshot.copy(stale = isStale(snapshot.fetchedAtMs))
            }
            val now = System.currentTimeMillis()
            val toFetch = if (force) {
                ids
            } else {
                ids.filter { id ->
                    val fetchedAt = snapshot.fetchedAtById[id]
                    fetchedAt == null || now - fetchedAt > TTL_MS
                }
            }
            if (toFetch.isEmpty()) {
                return@withLock snapshot.copy(stale = false)
            }
            val fetched = try {
                client.fetchSchedules(toFetch)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            if (fetched == null) {
                return@withLock snapshot.copy(stale = true)
            }
            // Replace the fetched ids wholesale (a finished show
            // must stop appearing), keep other cached ids, and
            // prune episodes that aired more than a week ago.
            // Fetched ids with no episodes stay as explicit empty
            // lists: that is the negative cache.
            val merged = snapshot.schedules.toMutableMap()
            for (id in toFetch) {
                merged[id] = fetched[id].orEmpty()
            }
            val fetchedAtById = snapshot.fetchedAtById.toMutableMap()
            for (id in toFetch) {
                fetchedAtById[id] = now
            }
            val pruned = merged
                .mapValues { (_, entries) ->
                    entries.filter { it.airingAtSec * 1000 >= now - PRUNE_AFTER_MS }
                }
                .filter { (id, entries) ->
                    // Drop long-expired empty rows for works no
                    // longer requested, so the file stays bounded;
                    // fresh empties are the negative cache and stay.
                    entries.isNotEmpty() ||
                        id in ids ||
                        (fetchedAtById[id]?.let { now - it <= TTL_MS } == true)
                }
            val keptFetchedAt = fetchedAtById.filterKeys { it in pruned || it in ids }
            writeCache(pruned, keptFetchedAt, now)
            Snapshot(
                schedules = pruned,
                fetchedAtMs = now,
                stale = false,
                fetchedAtById = keptFetchedAt,
            )
        }
    }

    private fun isStale(fetchedAtMs: Long): Boolean =
        fetchedAtMs <= 0L || System.currentTimeMillis() - fetchedAtMs > TTL_MS

    private fun readCache(): Snapshot {
        val file = cacheFile
        if (!file.isFile) return Snapshot(emptyMap(), 0L, stale = true)
        return try {
            val root = Json.parseToJsonElement(file.readText()).jsonObject
            val fetchedAt = root["fetchedAtMs"]?.jsonPrimitive?.longOrNull ?: 0L
            val works = root["works"]?.jsonObject ?: return Snapshot(emptyMap(), 0L, true)
            val schedules = works.entries.mapNotNull { (idText, element) ->
                val id = idText.toLongOrNull() ?: return@mapNotNull null
                val entries = (element as? JsonArray).orEmpty().mapNotNull { node ->
                    val obj = node.jsonObject
                    val episode = obj["episode"]?.jsonPrimitive?.intOrNull
                        ?: return@mapNotNull null
                    val airingAt = obj["airingAtSec"]?.jsonPrimitive?.longOrNull
                        ?: return@mapNotNull null
                    AiringEntry(
                        anilistId = id,
                        episode = episode,
                        airingAtSec = airingAt,
                        isAdult = obj["isAdult"]?.jsonPrimitive?.booleanOrNull,
                        // Explicit-tag evidence (e.g. "Hentai");
                        // old caches without it read as empty and
                        // refresh within the TTL.
                        genres = (obj["genres"] as? JsonArray)
                            ?.mapNotNull {
                                it.jsonPrimitive.contentOrNull
                            }
                            .orEmpty(),
                    )
                }
                id to entries
            }.toMap()
            val fetchedAtById = root["fetchedAtById"]?.jsonObject
                ?.entries
                ?.mapNotNull { (idText, element) ->
                    val id = idText.toLongOrNull() ?: return@mapNotNull null
                    val at = element.jsonPrimitive.longOrNull ?: return@mapNotNull null
                    id to at
                }
                ?.toMap()
                // Pre-negative-cache files: ids present in the file
                // were fetched at the global time; empty-schedule
                // ids were never stored and refetch exactly once.
                ?: schedules.keys.associateWith { fetchedAt }
            Snapshot(
                schedules = schedules,
                fetchedAtMs = fetchedAt,
                stale = isStale(fetchedAt),
                fetchedAtById = fetchedAtById,
            )
        } catch (_: Exception) {
            // A corrupt cache is a cache miss, never a crash.
            Snapshot(emptyMap(), 0L, stale = true)
        }
    }

    private fun writeCache(
        schedules: Map<Long, List<AiringEntry>>,
        fetchedAtById: Map<Long, Long>,
        fetchedAtMs: Long,
    ) {
        try {
            val file = cacheFile
            file.parentFile?.mkdirs()
            val json = buildJsonObject {
                put("fetchedAtMs", fetchedAtMs)
                putJsonObject("fetchedAtById") {
                    fetchedAtById.forEach { (id, at) -> put(id.toString(), at) }
                }
                putJsonObject("works") {
                    schedules.forEach { (id, entries) ->
                        putJsonArray(id.toString()) {
                            entries.forEach { entry ->
                                add(
                                    buildJsonObject {
                                        put("episode", entry.episode)
                                        put("airingAtSec", entry.airingAtSec)
                                        entry.isAdult?.let { put("isAdult", it) }
                                        if (entry.genres.isNotEmpty()) {
                                            putJsonArray("genres") {
                                                entry.genres.forEach {
                                                    add(it)
                                                }
                                            }
                                        }
                                    },
                                )
                            }
                        }
                    }
                }
            }
            // Write-then-rename so a process death mid-write cannot
            // leave a torn cache behind.
            val tmp = File(file.parentFile, file.name + ".tmp")
            tmp.writeText(json.toString())
            if (!tmp.renameTo(file)) {
                file.writeText(json.toString())
                tmp.delete()
            }
        } catch (_: Exception) {
            // Cache persistence is best-effort; fresh data is
            // already in memory for this render.
        }
    }

    companion object {
        const val TTL_MS = 12L * 60 * 60 * 1000
        private const val PRUNE_AFTER_MS = 7L * 24 * 60 * 60 * 1000

        /** Shared across instances: one cache file, one writer. */
        private val cacheMutex = Mutex()
    }
}

private fun JsonArray?.orEmpty(): JsonArray = this ?: JsonArray(emptyList())

package eu.kanade.tachiyomi.ui.player.loader

import eu.kanade.tachiyomi.animesource.AnimeSource
import eu.kanade.tachiyomi.animesource.model.Hoster
import eu.kanade.tachiyomi.animesource.model.Video
import eu.kanade.tachiyomi.animesource.online.AnimeHttpSource
import eu.kanade.tachiyomi.ui.player.controls.components.sheets.HosterState
import eu.kanade.tachiyomi.ui.player.controls.components.sheets.getChangedAt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import tachiyomi.domain.download.AnimeQualitySelector
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.cancellation.CancellationException

class HosterLoader {
    companion object {

        // Resolved-stream cache: auto-start races every server's
        // resolve in parallel and quality switches / preloads then
        // reuse the winner's (and the preloaded losers') links
        // instead of paying the extraction round-trip again.
        // Stream tokens expire, so entries live only a few minutes.
        private const val RESOLVED_CACHE_TTL_MS = 5 * 60 * 1000L
        private val resolvedCache = ConcurrentHashMap<String, Pair<Long, Video>>()

        private fun resolvedCacheKey(source: AnimeSource?, video: Video): String =
            "${source?.id}:${video.videoUrl}:${video.videoTitle}:${video.internalData.hashCode()}"

        /**
         * Check for the best video from the current hosterState.
         *
         * The first video with the `preferred` attribute is selected, however
         * if no such video is selected the first video with a non-empty url is selected.
         * If there are no viable videos at all, an error is thrown.
         *
         * @return the indices of the hoster & video
         */
        fun selectBestVideo(hosterState: List<HosterState>): Pair<Int, Int> {
            val availableHosters = hosterState.withIndex()
                .filter { (_, state) -> state is HosterState.Ready }

            // Check for first preferred
            val isPreferred: (Pair<Video, Video.State>) -> Boolean = { (v, s) ->
                v.preferred && (s == Video.State.READY || s == Video.State.QUEUE)
            }
            val prefHosterIdx = availableHosters.indexOfFirst {
                (it.value as HosterState.Ready).let { hoster ->
                    hoster.videoList zip hoster.videoState
                }.any(isPreferred)
            }
            if (prefHosterIdx != -1) {
                val videoList = (availableHosters[prefHosterIdx].value as HosterState.Ready).let { hoster ->
                    hoster.videoList zip hoster.videoState
                }
                val prefVideoIdx = videoList.indexOfFirst(isPreferred)
                return availableHosters[prefHosterIdx].index to prefVideoIdx
            }

            // Check for first video with non-empty url. The literal
            // "null" is the ext-lib placeholder for an unresolved
            // video page URL, never a playable stream.
            val firstValid: (Pair<Video, Video.State>) -> Boolean = { (v, s) ->
                v.videoUrl.isNotEmpty() && v.videoUrl != "null" &&
                    (s == Video.State.READY || s == Video.State.QUEUE)
            }
            val firstAvailableHosterIdx = availableHosters.indexOfFirst {
                (it.value as HosterState.Ready).let { hoster ->
                    hoster.videoList zip hoster.videoState
                }.any(firstValid)
            }
            if (firstAvailableHosterIdx != -1) {
                val videoList = (availableHosters[firstAvailableHosterIdx].value as HosterState.Ready).let { hoster ->
                    hoster.videoList zip hoster.videoState
                }
                val firstVideoIdx = videoList.indexOfFirst(firstValid)
                return availableHosters[firstAvailableHosterIdx].index to firstVideoIdx
            }

            // Unresolved QUEUE videos (empty url until resolveVideo
            // runs in loadVideo) are still real candidates: the
            // fallback chain must be able to reach servers whose
            // links were never resolved because another server was
            // picked first. Without this pass, one dead preferred
            // server exhausted playback while playable servers sat
            // untouched in the list.
            val unresolved: (Pair<Video, Video.State>) -> Boolean = { (_, s) ->
                s == Video.State.QUEUE
            }
            val unresolvedHosterIdx = availableHosters.indexOfFirst {
                (it.value as HosterState.Ready).let { hoster ->
                    hoster.videoList zip hoster.videoState
                }.any(unresolved)
            }
            if (unresolvedHosterIdx != -1) {
                val videoList = (availableHosters[unresolvedHosterIdx].value as HosterState.Ready).let { hoster ->
                    hoster.videoList zip hoster.videoState
                }
                val videoIdx = videoList.indexOfFirst(unresolved)
                return availableHosters[unresolvedHosterIdx].index to videoIdx
            }

            // No success
            return Pair(-1, -1)
        }

        class EarlyReturnException(val video: Video) : Exception()

        /**
         * Return the first loaded and valid "best" video, based on the criteria in the function `selectBestVideo` above.
         *
         * @param source The source for the episode
         * @param hosterList the list of hosters
         * @return the video, or null if no valid video was found
         */
        suspend fun getBestVideo(source: AnimeSource, hosterList: List<Hoster>): Video? {
            val hosterStates = MutableList<HosterState>(hosterList.size) { HosterState.Idle("") }

            return try {
                withContext(Dispatchers.IO) {
                    hosterList.mapIndexed { hosterIdx, hoster ->
                        async {
                            val hosterState = EpisodeLoader.loadHosterVideos(source, hoster)
                            hosterStates[hosterIdx] = hosterState

                            if (hosterState is HosterState.Ready) {
                                val prefIndex = hosterState.videoList.indexOfFirst { it.preferred && !it.initialized }
                                if (prefIndex != -1) {
                                    val video = hosterState.videoList[prefIndex]
                                    hosterStates[hosterIdx] =
                                        (hosterStates[hosterIdx] as HosterState.Ready).getChangedAt(
                                            prefIndex,
                                            video,
                                            Video.State.LOAD_VIDEO,
                                        )

                                    val resolvedVideo = getResolvedVideo(source, video)
                                    if (resolvedVideo?.videoUrl?.isNotEmpty() == true) {
                                        coroutineContext.cancelChildren()
                                        throw EarlyReturnException(resolvedVideo)
                                    }

                                    hosterStates[hosterIdx] =
                                        (hosterStates[hosterIdx] as HosterState.Ready).getChangedAt(
                                            prefIndex,
                                            video,
                                            Video.State.ERROR,
                                        )
                                }
                            }
                        }
                    }.awaitAll()

                    var (hosterIdx, videoIdx) = selectBestVideo(hosterStates)
                    while (hosterIdx != -1) {
                        val hosterState = hosterStates[hosterIdx] as HosterState.Ready
                        val video = hosterState.videoList[videoIdx]
                        hosterStates[hosterIdx] =
                            (hosterStates[hosterIdx] as HosterState.Ready).getChangedAt(
                                videoIdx,
                                video,
                                Video.State.LOAD_VIDEO,
                            )

                        val resolvedVideo = getResolvedVideo(source, video)
                        if (resolvedVideo?.videoUrl?.isNotEmpty() == true) {
                            coroutineContext.cancelChildren()
                            return@withContext resolvedVideo
                        }

                        hosterStates[hosterIdx] =
                            (hosterStates[hosterIdx] as HosterState.Ready).getChangedAt(
                                videoIdx,
                                video,
                                Video.State.ERROR,
                            )
                        val newResult = selectBestVideo(hosterStates)
                        hosterIdx = newResult.first
                        videoIdx = newResult.second
                    }

                    coroutineContext.cancelChildren()
                    return@withContext null
                }
            } catch (e: EarlyReturnException) {
                e.video
            }
        }

        suspend fun loadAvailableQualities(
            source: AnimeSource,
            hosterList: List<Hoster>,
        ): List<AnimeQualitySelector.QualityOption> {
            val videos = withContext(Dispatchers.IO) {
                hosterList.map { hoster ->
                    async {
                        val state = EpisodeLoader.loadHosterVideos(source, hoster)
                        if (state is HosterState.Ready) state.videoList else emptyList()
                    }
                }.awaitAll().flatten()
            }
            return AnimeQualitySelector.extractOptions(
                candidates = videos,
                resolutionOf = { it.resolution },
                titleOf = { it.videoTitle },
                bitrateOf = { it.bitrate },
            )
        }

        suspend fun getVideoForQuality(
            source: AnimeSource,
            hosterList: List<Hoster>,
            preferredResolution: Int,
        ): AnimeQualitySelector.SelectionResult<Video>? {
            if (preferredResolution == AnimeQualitySelector.QUALITY_AUTO) {
                val best = getBestVideo(source, hosterList) ?: return null
                return AnimeQualitySelector.SelectionResult(
                    chosen = best,
                    resolvedResolution = AnimeQualitySelector.parseResolution(best.resolution, best.videoTitle),
                    usedFallback = false,
                )
            }

            return withContext(Dispatchers.IO) {
                val allVideos = hosterList.map { hoster ->
                    async {
                        val state = EpisodeLoader.loadHosterVideos(source, hoster)
                        if (state is HosterState.Ready) state.videoList else emptyList()
                    }
                }.awaitAll().flatten().toMutableList()

                while (allVideos.isNotEmpty()) {
                    val picked = AnimeQualitySelector.selectCandidate(
                        candidates = allVideos,
                        preferredResolution = preferredResolution,
                        resolutionOf = { it.resolution },
                        titleOf = { it.videoTitle },
                        isPreferred = { it.preferred },
                    ) ?: break
                    allVideos.remove(picked.chosen)

                    val resolved = getResolvedVideo(source, picked.chosen)
                    if (resolved?.videoUrl?.isNotEmpty() == true) {
                        return@withContext AnimeQualitySelector.SelectionResult(
                            chosen = resolved,
                            resolvedResolution = picked.resolvedResolution,
                            usedFallback = picked.usedFallback,
                        )
                    }
                }
                null
            }
        }

        suspend fun getResolvedVideo(
            source: AnimeSource?,
            video: Video,
            timeoutMs: Long = 30_000,
            forceFresh: Boolean = false,
        ): Video? {
            val cacheKey = resolvedCacheKey(source, video)
            if (forceFresh) resolvedCache.remove(cacheKey)
            if (!forceFresh) {
                resolvedCache[cacheKey]?.let { (storedAt, cached) ->
                    if (System.currentTimeMillis() - storedAt < RESOLVED_CACHE_TTL_MS) {
                        return cached
                    }
                    resolvedCache.remove(cacheKey)
                }
            }
            val toResolve = if (forceFresh) video.copy(initialized = false) else video
            val resolvedVideo = if (source is AnimeHttpSource && !toResolve.initialized) {
                try {
                    withTimeoutOrNull(timeoutMs) { source.resolveVideo(toResolve) }
                } catch (e: Exception) {
                    if (e is CancellationException) {
                        throw e
                    }

                    null
                }
            } else {
                video
            }

            // Resolved links bypassed EpisodeLoader.sanitizeVideo
            // (only list-time videos were sanitized): an Arabic /
            // spaced stream URL or Referer from resolveVideo reached
            // mpv raw and failed as "loading failed". Sanitize here
            // too, and treat the "null" placeholder as no video.
            val sanitized = resolvedVideo?.let { EpisodeLoader.sanitizeVideo(it) }
            val result = sanitized
                ?.takeIf { it.videoUrl.isNotEmpty() && it.videoUrl != "null" }
                ?.copy(initialized = true)
            if (result != null) {
                if (resolvedCache.size > 64) resolvedCache.clear()
                resolvedCache[cacheKey] = System.currentTimeMillis() to result
            }
            return result
        }
    }
}

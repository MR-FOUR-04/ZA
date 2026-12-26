package eu.kanade.tachiyomi.ui.player.loader

import eu.kanade.domain.items.episode.model.toSEpisode
import eu.kanade.tachiyomi.animesource.AnimeSource
import eu.kanade.tachiyomi.animesource.model.Hoster
import eu.kanade.tachiyomi.animesource.model.Hoster.Companion.toHosterList
import eu.kanade.tachiyomi.animesource.model.SEpisode
import eu.kanade.tachiyomi.animesource.model.Video
import eu.kanade.tachiyomi.animesource.online.AnimeHttpSource
import eu.kanade.tachiyomi.animesource.online.ParsedAnimeHttpSource
import eu.kanade.tachiyomi.data.download.anime.AnimeDownloadManager
import eu.kanade.tachiyomi.network.HeaderSanitizer
import eu.kanade.tachiyomi.network.HeaderSanitizer.sanitized
import eu.kanade.tachiyomi.ui.player.controls.components.sheets.HosterState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull
import tachiyomi.domain.entries.anime.model.Anime
import tachiyomi.domain.items.episode.model.Episode
import tachiyomi.source.local.entries.anime.LocalAnimeSource
import tachiyomi.source.local.io.anime.LocalAnimeSourceFileSystem
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

/**
 * Loader used to retrieve the hosters for a given episode.
 */
class EpisodeLoader {
    companion object {

        /**
         * Returns a list of hosters of an [episode] based on the type of [source] used.
         *
         * @param episode the episode being parsed.
         * @param anime the anime of the episode.
         * @param source the source of the anime.
         */
        suspend fun getHosters(episode: Episode, anime: Anime, source: AnimeSource): List<Hoster> {
            val isDownloaded = isDownload(episode, anime)
            // A hung extension/WebView solve must not leave the player
            // on a black 00:00 screen forever: bound extraction.
            return withTimeoutOrNull(45_000) {
                when {
                    isDownloaded -> getHostersOnDownloaded(episode, anime, source)
                    source is AnimeHttpSource -> getHostersOnHttp(episode, source)
                    source is LocalAnimeSource -> getHostersOnLocal(episode)
                    else -> error("source not supported")
                }
            } ?: emptyList()
        }

        /**
         * Returns true if the given [episode] is downloaded.
         *
         * @param episode the episode being parsed.
         * @param anime the anime of the episode.
         */
        fun isDownload(episode: Episode, anime: Anime): Boolean {
            val downloadManager: AnimeDownloadManager = Injekt.get()
            return downloadManager.isEpisodeDownloaded(
                episode.name,
                episode.scanlator,
                anime.title,
                anime.source,
                skipCache = true,
            )
        }

        private fun checkHasHosters(source: AnimeHttpSource): Boolean {
            var current: Class<in AnimeHttpSource> = source.javaClass
            while (true) {
                if (current == ParsedAnimeHttpSource::class.java ||
                    current == AnimeHttpSource::class.java ||
                    current == AnimeSource::class.java
                ) {
                    return false
                }
                if (current.declaredMethods.any {
                        it.name in
                            listOf("getHosterList", "hosterListRequest", "hosterListParse")
                    }
                ) {
                    return true
                }
                current = current.superclass ?: return false
            }
        }

        /**
         * Returns a list of hosters when the [episode] is online.
         *
         * @param episode the episode being parsed.
         * @param source the online source of the episode.
         */
        private suspend fun getHostersOnHttp(episode: Episode, source: AnimeHttpSource): List<Hoster> {
            suspend fun fetch(sEpisode: SEpisode): List<Hoster> {
                // TODO(1.6): Remove else block when dropping support for ext lib <1.6
                return if (checkHasHosters(source)) {
                    source.getHosterList(sEpisode)
                        .let { source.run { it.sortHosters() } }
                } else {
                    source.getVideoList(sEpisode)
                        .let { source.run { it.sortVideos() } }
                        .toHosterList()
                }
            }

            val hosters = try {
                fetch(episode.toSEpisode())
            } catch (e: Throwable) {
                // Extensions that build a Referer from the episode page
                // URL throw inside OkHttp when the slug contains Arabic
                // (or other non-ASCII) text: "Unexpected char 0x627 ...
                // in Referer value". Retry once with the percent-encoded
                // URL, which is the same address on the wire, instead of
                // killing playback before it starts.
                if (!HeaderSanitizer.isHeaderValueError(e)) throw e
                val encoded = episode.toSEpisode().apply {
                    url = HeaderSanitizer.sanitizeUrl(url)
                    preview_url = preview_url?.let(HeaderSanitizer::sanitizeUrl)
                }
                if (encoded.url == episode.url) throw e
                fetch(encoded)
            }
            return hosters.map { hoster ->
                hoster.copy(videoList = hoster.videoList?.map(::sanitizeVideo))
            }
        }

        /**
         * Percent-encode non-ASCII in stream/track URLs and rebuild
         * headers sanitized, so mpv/ffmpeg/external players never
         * receive a value they (or OkHttp) reject.
         */
        internal fun sanitizeVideo(video: Video): Video {
            return video.copy(
                videoUrl = if (video.videoUrl.startsWith("http")) {
                    HeaderSanitizer.sanitizeUrl(video.videoUrl)
                } else {
                    video.videoUrl
                },
                headers = video.headers?.sanitized(),
                subtitleTracks = video.subtitleTracks.map {
                    it.copy(url = HeaderSanitizer.sanitizeUrl(it.url))
                },
                audioTracks = video.audioTracks.map {
                    it.copy(url = HeaderSanitizer.sanitizeUrl(it.url))
                },
            )
        }

        /**
         * Returns the hoster when the [episode] is downloaded.
         *
         * @param episode the episode being parsed.
         * @param anime the anime of the episode.
         * @param source the source of the anime.
         */
        private fun getHostersOnDownloaded(
            episode: Episode,
            anime: Anime,
            source: AnimeSource,
        ): List<Hoster> {
            val downloadManager: AnimeDownloadManager = Injekt.get()
            return try {
                val video = downloadManager.buildVideo(source, anime, episode)
                listOf(video).toHosterList()
            } catch (e: Throwable) {
                emptyList()
            }
        }

        /**
         * Returns the hoster when the [episode] is from local source.
         *
         * @param episode the episode being parsed.
         */
        private fun getHostersOnLocal(
            episode: Episode,
        ): List<Hoster> {
            return try {
                val (animeDirName, episodeName) = episode.url.split('/', limit = 2)
                val fileSystem: LocalAnimeSourceFileSystem = Injekt.get()
                val videoFile = fileSystem.getBaseDirectory()
                    ?.findFile(animeDirName)
                    ?.findFile(episodeName)
                val videoUri = videoFile!!.uri

                val video = Video(
                    videoUri.toString(),
                    "Local source: ${episode.url}",
                )
                listOf(video).toHosterList()
            } catch (e: Exception) {
                emptyList()
            }
        }

        /**
         * Returns a list of videos of a [hoster] based on the type of [source] used.
         * Note that for every type of episode except non-downloaded online, `videoList`
         * will be set to null.
         *
         * @param source the source of the anime.
         * @param hoster the hoster.
         */
        private suspend fun getVideos(source: AnimeSource, hoster: Hoster): List<Video> {
            suspend fun fetch(target: Hoster): List<Video> = when {
                target.videoList != null && source is AnimeHttpSource ->
                    target.videoList!!.parseVideoUrls(source)

                target.videoList != null -> target.videoList!!

                source is AnimeHttpSource -> getVideosOnHttp(source, target)

                else -> error("source not supported")
            }

            val videos = try {
                fetch(hoster)
            } catch (e: Throwable) {
                // Same Arabic-Referer failure as getHostersOnHttp, one
                // level down: the extension builds headers from the
                // hoster page URL. Retry with it percent-encoded.
                if (!HeaderSanitizer.isHeaderValueError(e)) throw e
                val encodedUrl = HeaderSanitizer.sanitizeUrl(hoster.hosterUrl)
                if (encodedUrl == hoster.hosterUrl) throw e
                fetch(hoster.copy(hosterUrl = encodedUrl))
            }

            val sanitized = videos.map(::sanitizeVideo)
            return if (source is AnimeHttpSource) {
                source.run { sanitized.sortVideos() }
            } else {
                sanitized
            }
        }

        /**
         * Returns a list of hosters when the [episode] is online.
         *
         * @param source the online source of the episode.
         * @param hoster the hoster.
         */
        private suspend fun getVideosOnHttp(source: AnimeHttpSource, hoster: Hoster): List<Video> {
            return source.getVideoList(hoster)
                .parseVideoUrls(source)
        }

        // TODO(1.6): Remove after ext lib bump
        private suspend fun List<Video>.parseVideoUrls(source: AnimeHttpSource): List<Video> {
            return this.map { video ->
                if (video.videoUrl != "null") return@map video

                val newVideoUrl = source.getVideoUrl(video)
                video.copy(videoUrl = newVideoUrl)
            }
        }

        suspend fun loadHosterVideos(source: AnimeSource, hoster: Hoster, force: Boolean = false): HosterState {
            if (!force && hoster.lazy) {
                return HosterState.Idle(hoster.hosterName)
            }

            return try {
                val videos = withTimeoutOrNull(30_000) { getVideos(source, hoster) }
                    ?: return HosterState.Error(hoster.hosterName)
                HosterState.Ready(hoster.hosterName, videos, List(videos.size) { Video.State.QUEUE })
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                HosterState.Error(hoster.hosterName)
            }
        }
    }
}

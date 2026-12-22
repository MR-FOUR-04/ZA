package eu.kanade.presentation.entries.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import eu.kanade.presentation.entries.anime.components.EpisodeDownloadAction
import eu.kanade.presentation.entries.manga.components.ChapterDownloadAction
import eu.kanade.tachiyomi.data.download.anime.AnimeDownloadManager
import eu.kanade.tachiyomi.data.download.anime.model.AnimeDownload
import eu.kanade.tachiyomi.data.download.manga.MangaDownloadManager
import eu.kanade.tachiyomi.data.download.manga.model.MangaDownload
import eu.kanade.tachiyomi.ui.entries.anime.AnimeScreenModel
import eu.kanade.tachiyomi.ui.entries.anime.EpisodeList
import eu.kanade.tachiyomi.ui.entries.manga.ChapterList
import eu.kanade.tachiyomi.ui.entries.manga.MangaScreenModel
import eu.kanade.tachiyomi.ui.player.loader.EpisodeLoader
import eu.kanade.tachiyomi.ui.player.loader.HosterLoader
import tachiyomi.core.common.util.lang.withIOContext
import tachiyomi.domain.download.AnimeQualitySelector
import tachiyomi.domain.download.service.DownloadPreferences
import tachiyomi.presentation.core.util.collectAsState
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

private const val DEFAULT_CHAPTER_ESTIMATE_BYTES = 8L * 1_024L * 1_024L

/**
 * Connects [VerseDownloadSheet] to [MangaDownloadManager] for a manga/manhwa work page.
 */
@Composable
fun VerseMangaDownloadSheetHost(
    state: MangaScreenModel.State.Success,
    onDownloadChapter: (List<ChapterList.Item>, ChapterDownloadAction) -> Unit,
    onDismissRequest: () -> Unit,
) {
    val downloadManager = remember { Injekt.get<MangaDownloadManager>() }
    val speedBytesPerSec by downloadManager.downloadSpeedBytesPerSec.collectAsState()
    val isRunning by downloadManager.isDownloaderRunning.collectAsState(initial = downloadManager.isRunning)

    var usedBytes by remember { mutableLongStateOf(0L) }
    val downloadedCount = remember(state.chapters) { state.chapters.count { it.isDownloaded } }
    LaunchedEffect(state.manga.id, downloadedCount) {
        usedBytes = withIOContext { downloadManager.getDownloadSize(state.manga) }
    }

    val chapterById = remember(state.chapters) { state.chapters.associateBy { it.id } }
    val sheetItems = remember(state.chapters) {
        // Order chapters oldest-to-newest (chapter 1 first) for intuitive batch selection.
        state.chapters
            .sortedByDescending { it.chapter.sourceOrder }
            .map { item ->
                VerseDownloadItem(
                    id = item.id,
                    title = item.chapter.name,
                    subtitle = item.chapter.scanlator,
                    isDownloaded = item.isDownloaded,
                    isDownloading = item.downloadState == MangaDownload.State.DOWNLOADING,
                    isQueued = item.downloadState == MangaDownload.State.QUEUE,
                    progress = item.downloadProgress,
                    estimatedBytes = DEFAULT_CHAPTER_ESTIMATE_BYTES,
                )
            }
    }

    VerseDownloadSheet(
        title = state.manga.title,
        coverData = state.manga,
        items = sheetItems,
        usedBytes = usedBytes,
        speedBytesPerSec = speedBytesPerSec,
        isDownloaderRunning = isRunning,
        isAnime = false,
        onDownloadSelected = { ids ->
            val chapters = ids.mapNotNull { chapterById[it] }
            if (chapters.isNotEmpty()) {
                onDownloadChapter(chapters, ChapterDownloadAction.START)
            }
        },
        onDownloadAll = { ids ->
            val chapters = ids.mapNotNull { chapterById[it] }
            if (chapters.isNotEmpty()) {
                onDownloadChapter(chapters, ChapterDownloadAction.START)
            }
        },
        onDeleteItem = { id ->
            chapterById[id]?.let { onDownloadChapter(listOf(it), ChapterDownloadAction.DELETE) }
        },
        onCancelItem = { id ->
            chapterById[id]?.let { onDownloadChapter(listOf(it), ChapterDownloadAction.CANCEL) }
        },
        onTogglePause = {
            if (isRunning) {
                downloadManager.pauseDownloads()
            } else {
                downloadManager.startDownloads(clearUserPause = true)
            }
        },
        onCancelActive = {
            val active = state.chapters.filter {
                it.downloadState == MangaDownload.State.DOWNLOADING ||
                    it.downloadState == MangaDownload.State.QUEUE
            }
            if (active.isNotEmpty()) {
                onDownloadChapter(active, ChapterDownloadAction.CANCEL)
            }
        },
        onDismissRequest = onDismissRequest,
    )
}

/**
 * Connects [VerseDownloadSheet] to [AnimeDownloadManager] and source quality discovery
 * for an anime work page.
 */
@Composable
fun VerseAnimeDownloadSheetHost(
    state: AnimeScreenModel.State.Success,
    onDownloadEpisode: (List<EpisodeList.Item>, EpisodeDownloadAction) -> Unit,
    onDismissRequest: () -> Unit,
) {
    val downloadManager = remember { Injekt.get<AnimeDownloadManager>() }
    val downloadPreferences = remember { Injekt.get<DownloadPreferences>() }
    val speedBytesPerSec by downloadManager.downloadSpeedBytesPerSec.collectAsState()
    val isRunning by downloadManager.isDownloaderRunning.collectAsState(initial = downloadManager.isRunning)
    val preferredQuality by downloadPreferences.defaultAnimeDownloadQuality().collectAsState()

    var usedBytes by remember { mutableLongStateOf(0L) }
    var availableQualities by remember {
        mutableStateOf<List<AnimeQualitySelector.QualityOption>>(emptyList())
    }
    var isLoadingQualities by remember { mutableStateOf(false) }
    var fallbackNotice by remember { mutableStateOf<VerseDownloadFallbackNotice?>(null) }

    val downloadedCount = remember(state.episodes) { state.episodes.count { it.isDownloaded } }
    LaunchedEffect(state.anime.id, downloadedCount) {
        usedBytes = withIOContext { downloadManager.getDownloadSize(state.anime) }
    }

    // Observe graceful fallback notices emitted if a specific episode lacks the chosen quality.
    LaunchedEffect(state.anime.title) {
        downloadManager.qualityFallbackEvent.collect { event ->
            if (event.animeTitle == state.anime.title) {
                fallbackNotice = VerseDownloadFallbackNotice(
                    episodeName = event.episodeName,
                    requestedResolution = event.requestedResolution,
                    actualResolution = event.actualResolution,
                )
            }
        }
    }

    // Probe real qualities supported by this source using the first available episode.
    val sampleEpisode = remember(state.episodes) {
        state.episodes.firstOrNull { !it.episode.seen }?.episode
            ?: state.episodes.firstOrNull()?.episode
    }
    LaunchedEffect(sampleEpisode?.id, state.source.id) {
        val episode = sampleEpisode ?: return@LaunchedEffect
        isLoadingQualities = true
        availableQualities = try {
            withIOContext {
                val hosters = EpisodeLoader.getHosters(episode, state.anime, state.source)
                if (hosters.isEmpty()) {
                    emptyList()
                } else {
                    HosterLoader.loadAvailableQualities(state.source, hosters)
                }
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
            emptyList()
        } finally {
            isLoadingQualities = false
        }
    }

    val episodeEstimateBytes = remember(preferredQuality, availableQualities) {
        availableQualities.firstOrNull { it.resolution == preferredQuality }?.estimatedBytes
            ?: AnimeQualitySelector.estimateEpisodeSizeBytes(
                resolution = preferredQuality.takeIf { it > 0 },
            )
    }

    val episodeById = remember(state.episodes) { state.episodes.associateBy { it.id } }
    val sheetItems = remember(state.episodes, episodeEstimateBytes) {
        // Order episodes oldest-to-newest (episode 1 first) for intuitive batch selection.
        state.episodes
            .sortedByDescending { it.episode.sourceOrder }
            .map { item ->
                VerseDownloadItem(
                    id = item.id,
                    title = item.episode.name,
                    subtitle = item.episode.scanlator,
                    isDownloaded = item.isDownloaded,
                    isDownloading = item.downloadState == AnimeDownload.State.DOWNLOADING,
                    isQueued = item.downloadState == AnimeDownload.State.QUEUE,
                    progress = item.downloadProgress,
                    estimatedBytes = episodeEstimateBytes,
                )
            }
    }

    VerseDownloadSheet(
        title = state.anime.title,
        coverData = state.anime,
        items = sheetItems,
        usedBytes = usedBytes,
        speedBytesPerSec = speedBytesPerSec,
        isDownloaderRunning = isRunning,
        isAnime = true,
        selectedQuality = preferredQuality,
        availableQualities = availableQualities,
        isLoadingQualities = isLoadingQualities,
        fallbackNotice = fallbackNotice,
        onSelectQuality = { quality ->
            downloadPreferences.defaultAnimeDownloadQuality().set(quality)
            fallbackNotice = null
        },
        onDownloadSelected = { ids ->
            val episodes = ids.mapNotNull { episodeById[it] }
            if (episodes.isNotEmpty()) {
                onDownloadEpisode(episodes, EpisodeDownloadAction.START)
            }
        },
        onDownloadAll = { ids ->
            val episodes = ids.mapNotNull { episodeById[it] }
            if (episodes.isNotEmpty()) {
                onDownloadEpisode(episodes, EpisodeDownloadAction.START)
            }
        },
        onDeleteItem = { id ->
            episodeById[id]?.let { onDownloadEpisode(listOf(it), EpisodeDownloadAction.DELETE) }
        },
        onCancelItem = { id ->
            episodeById[id]?.let { onDownloadEpisode(listOf(it), EpisodeDownloadAction.CANCEL) }
        },
        onTogglePause = {
            if (isRunning) {
                downloadManager.pauseDownloads()
            } else {
                downloadManager.startDownloads(clearUserPause = true)
            }
        },
        onCancelActive = {
            val active = state.episodes.filter {
                it.downloadState == AnimeDownload.State.DOWNLOADING ||
                    it.downloadState == AnimeDownload.State.QUEUE
            }
            if (active.isNotEmpty()) {
                onDownloadEpisode(active, EpisodeDownloadAction.CANCEL)
            }
        },
        onDismissRequest = onDismissRequest,
    )
}

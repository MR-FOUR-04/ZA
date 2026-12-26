package eu.kanade.tachiyomi.ui.more

import android.content.ActivityNotFoundException
import android.text.format.Formatter
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.CleaningServices
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import com.hippo.unifile.UniFile
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.entries.components.ItemCover
import eu.kanade.presentation.more.settings.screen.SettingsDataScreen
import eu.kanade.presentation.theme.VerseRadius
import eu.kanade.presentation.theme.VerseSpacing
import eu.kanade.presentation.theme.components.EmptyState
import eu.kanade.presentation.theme.components.SectionHeader
import eu.kanade.presentation.theme.components.VerseSecondaryButton
import eu.kanade.presentation.theme.verseAccentTextColor
import eu.kanade.presentation.util.Screen
import eu.kanade.tachiyomi.data.download.anime.AnimeDownloadCache
import eu.kanade.tachiyomi.data.download.anime.AnimeDownloadManager
import eu.kanade.tachiyomi.data.download.manga.MangaDownloadCache
import eu.kanade.tachiyomi.data.download.manga.MangaDownloadManager
import eu.kanade.tachiyomi.ui.download.DownloadsTab
import eu.kanade.tachiyomi.ui.entries.anime.AnimeScreen
import eu.kanade.tachiyomi.ui.entries.manga.MangaScreen
import eu.kanade.tachiyomi.util.size
import eu.kanade.tachiyomi.util.storage.DiskUtil
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import mihon.domain.extension.manga.model.MangaContentTier
import tachiyomi.core.common.i18n.stringResource
import tachiyomi.core.common.util.lang.launchIO
import tachiyomi.core.common.util.lang.withIOContext
import tachiyomi.domain.download.service.DownloadPreferences
import tachiyomi.domain.entries.anime.interactor.GetLibraryAnime
import tachiyomi.domain.entries.anime.model.Anime
import tachiyomi.domain.entries.anime.model.asAnimeCover
import tachiyomi.domain.entries.manga.interactor.GetLibraryManga
import tachiyomi.domain.entries.manga.model.Manga
import tachiyomi.domain.entries.manga.model.asMangaCover
import tachiyomi.domain.items.chapter.interactor.GetChaptersByMangaId
import tachiyomi.domain.items.episode.interactor.GetEpisodesByAnimeId
import tachiyomi.domain.source.anime.service.AnimeSourceManager
import tachiyomi.domain.source.manga.service.MangaSourceManager
import tachiyomi.domain.storage.service.StorageManager
import tachiyomi.domain.storage.service.StoragePreferences
import tachiyomi.domain.work.AdultPolicy
import tachiyomi.i18n.MR
import tachiyomi.i18n.action_pause
import tachiyomi.i18n.action_resume
import tachiyomi.i18n.file_picker_error
import tachiyomi.i18n.information_no_downloads
import tachiyomi.i18n.pref_category_downloads
import tachiyomi.i18n.verse_cancel
import tachiyomi.i18n.verse_delete
import tachiyomi.i18n.verse_dl_sheet_downloading
import tachiyomi.i18n.verse_dl_sheet_paused
import tachiyomi.i18n.verse_downloads_active_queue
import tachiyomi.i18n.verse_downloads_delete_all
import tachiyomi.i18n.verse_downloads_delete_all_subtitle
import tachiyomi.i18n.verse_downloads_delete_confirm
import tachiyomi.i18n.verse_downloads_delete_failed
import tachiyomi.i18n.verse_downloads_delete_partial
import tachiyomi.i18n.verse_downloads_delete_still_working
import tachiyomi.i18n.verse_downloads_delete_work_confirm
import tachiyomi.i18n.verse_downloads_deleted
import tachiyomi.i18n.verse_downloads_deleting
import tachiyomi.i18n.verse_downloads_deleting_hide
import tachiyomi.i18n.verse_downloads_downloaded_titles
import tachiyomi.i18n.verse_downloads_free_space
import tachiyomi.i18n.verse_downloads_free_space_confirm
import tachiyomi.i18n.verse_downloads_free_space_done
import tachiyomi.i18n.verse_downloads_free_space_none
import tachiyomi.i18n.verse_downloads_free_space_subtitle
import tachiyomi.i18n.verse_downloads_location
import tachiyomi.i18n.verse_downloads_location_app_folder
import tachiyomi.i18n.verse_downloads_location_loading
import tachiyomi.i18n.verse_downloads_see_titles
import tachiyomi.i18n.verse_downloads_used
import tachiyomi.i18n.verse_downloads_wifi_only
import tachiyomi.i18n.verse_downloads_wifi_only_subtitle
import tachiyomi.i18n.verse_downloads_work_meta
import tachiyomi.i18n.verse_work_hidden_title
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.components.material.TextButton
import tachiyomi.presentation.core.i18n.stringResource
import tachiyomi.presentation.core.util.collectAsState
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import androidx.compose.runtime.collectAsState as collectFlowAsState

/**
 * Downloads, in plain words: how much space downloads use, one button
 * to delete them all, a Wi-Fi-only switch, and where downloads live.
 * Speed limits, file formats and download slots stay under Advanced.
 */
class VerseDownloadsScreen : Screen() {

    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        val context = LocalContext.current
        val scope = rememberCoroutineScope()
        val snackbarHostState = remember { SnackbarHostState() }

        val downloadPreferences = remember { Injekt.get<DownloadPreferences>() }
        val storagePreferences = remember { Injekt.get<StoragePreferences>() }
        val storageManager = remember { Injekt.get<StorageManager>() }
        val mangaDownloadManager = remember { Injekt.get<MangaDownloadManager>() }
        val animeDownloadManager = remember { Injekt.get<AnimeDownloadManager>() }
        val mangaDownloadCache = remember { Injekt.get<MangaDownloadCache>() }
        val animeDownloadCache = remember { Injekt.get<AnimeDownloadCache>() }
        val getLibraryManga = remember { Injekt.get<GetLibraryManga>() }
        val getLibraryAnime = remember { Injekt.get<GetLibraryAnime>() }
        val getChaptersByMangaId = remember { Injekt.get<GetChaptersByMangaId>() }
        val getEpisodesByAnimeId = remember { Injekt.get<GetEpisodesByAnimeId>() }
        val mangaSourceManager = remember { Injekt.get<MangaSourceManager>() }
        val animeSourceManager = remember { Injekt.get<AnimeSourceManager>() }
        val sourcePreferences = remember { Injekt.get<SourcePreferences>() }

        // Explicit-hentai downloads mask below ALL (title and
        // cover hidden, opening disabled, delete allowed),
        // mirroring colored downloads. Mature/18+/NSFW-source
        // works alone never mask (owner policy 2026-12-25).
        val contentTier by sourcePreferences.mangaContentTierChanges()
            .collectFlowAsState(initial = sourcePreferences.mangaContentTier())

        val mangaQueue by mangaDownloadManager.queueState.collectFlowAsState()
        val animeQueue by animeDownloadManager.queueState.collectFlowAsState()
        val mangaRunning by mangaDownloadManager.isDownloaderRunning.collectFlowAsState(initial = false)
        val animeRunning by animeDownloadManager.isDownloaderRunning.collectFlowAsState(initial = false)
        val mangaSpeed by mangaDownloadManager.downloadSpeedBytesPerSec.collectFlowAsState()
        val animeSpeed by animeDownloadManager.downloadSpeedBytesPerSec.collectFlowAsState()

        val wifiOnly by downloadPreferences.downloadOnlyOverWifi().collectAsState()
        val storageDirPref = storagePreferences.baseStorageDirectory()
        val pickStorageLocation = SettingsDataScreen.storageLocationPicker(storageDirPref)
        val storageDir by storageDirPref.collectAsState()
        val appFolderText = stringResource(MR.strings.verse_downloads_location_app_folder)
        val locationLoadingText = stringResource(MR.strings.verse_downloads_location_loading)
        val filePickerErrorText = stringResource(MR.strings.file_picker_error)
        // The folder's plain name, never a raw path. Resolving it
        // touches storage, so it runs off the main thread and the
        // row shows a plain checking note until it lands.
        var storageLocationText by remember { mutableStateOf<String?>(null) }
        LaunchedEffect(storageDir) {
            storageLocationText = withIOContext {
                if (!storageDirPref.isSet()) {
                    appFolderText
                } else {
                    UniFile.fromUri(context, storageDir.toUri())?.name
                        ?.takeIf { it.isNotBlank() } ?: appFolderText
                }
            }
        }

        var downloadBytes by remember { mutableLongStateOf(-1L) }
        var downloadedWorks by remember { mutableStateOf<List<DownloadedWorkItem>>(emptyList()) }
        var isDeleting by remember { mutableStateOf(DownloadsSweep.isRunning) }
        var isFreeingSpace by remember { mutableStateOf(false) }
        // The deleting dialog can be hidden without stopping
        // the sweep; it returns on the next delete. Saveable,
        // so a rotation mid-sweep does not reshow a dialog
        // the user already hid.
        var deletingDialogDismissed by rememberSaveable { mutableStateOf(false) }
        var showDeleteConfirm by remember { mutableStateOf(false) }
        var showFreeSpaceConfirm by remember { mutableStateOf(false) }
        var pendingDeleteWork by remember { mutableStateOf<DownloadedWorkItem?>(null) }
        var sizeRefreshKey by remember { mutableIntStateOf(0) }
        val deletedText = stringResource(MR.strings.verse_downloads_deleted)
        val deleteFailedText = stringResource(MR.strings.verse_downloads_delete_failed)
        val deleteStillWorkingText = stringResource(
            MR.strings.verse_downloads_delete_still_working,
        )
        val deletePartialRes = MR.strings.verse_downloads_delete_partial
        val freeSpaceNoneText = stringResource(MR.strings.verse_downloads_free_space_none)
        val freeSpaceDoneRes = MR.strings.verse_downloads_free_space_done

        // Refresh list and storage when download caches change.
        LaunchedEffect(Unit) {
            merge(
                mangaDownloadCache.changes.drop(1),
                animeDownloadCache.changes.drop(1),
            ).collect {
                sizeRefreshKey += 1
            }
        }

        // Measured from the downloads folders themselves — the
        // same source the delete verdict re-reads — so orphaned
        // downloads count too, including ones left in a previous
        // storage location, and a cold start never shows a stale
        // zero from an empty cache. Re-measured on re-entry and
        // whenever the location changes.
        LaunchedEffect(sizeRefreshKey, storageDir) {
            val (totalBytes, works) = withIOContext {
                val bytes = storageManager.getKnownDownloadsDirectories().sumOf { it.size() }
                val mangaItems = getLibraryManga.await()
                    .distinctBy { it.manga.id }
                    .mapNotNull { lib ->
                        val count = mangaDownloadManager.getDownloadCount(lib.manga)
                        if (count <= 0) return@mapNotNull null
                        DownloadedWorkItem.MangaWork(
                            manga = lib.manga,
                            downloadCount = count,
                            sizeBytes = mangaDownloadManager.getDownloadSize(lib.manga),
                        )
                    }
                val animeItems = getLibraryAnime.await()
                    .distinctBy { it.anime.id }
                    .mapNotNull { lib ->
                        val count = animeDownloadManager.getDownloadCount(lib.anime)
                        if (count <= 0) return@mapNotNull null
                        DownloadedWorkItem.AnimeWork(
                            anime = lib.anime,
                            downloadCount = count,
                            sizeBytes = animeDownloadManager.getDownloadSize(lib.anime),
                        )
                    }
                bytes to (mangaItems + animeItems).sortedByDescending { it.sizeBytes }
            }
            downloadBytes = totalBytes
            downloadedWorks = works
        }

        val freeUpSpace: () -> Unit = {
            if (!isFreeingSpace && !isDeleting) {
                isFreeingSpace = true
                scope.launchIO {
                    var removedCount = 0
                    var freedBytes = 0L
                    var succeeded = false
                    try {
                        val beforeBytes = storageManager.getKnownDownloadsDirectories().sumOf { it.size() }
                        val mangaList = getLibraryManga.await().distinctBy { it.manga.id }
                        for (lib in mangaList) {
                            val manga = lib.manga
                            if (mangaDownloadManager.getDownloadCount(manga) <= 0) continue
                            val readDownloaded = getChaptersByMangaId.await(manga.id).filter { ch ->
                                ch.read && mangaDownloadManager.isChapterDownloaded(
                                    ch.name,
                                    ch.scanlator,
                                    manga.title,
                                    manga.source,
                                )
                            }
                            if (readDownloaded.isNotEmpty()) {
                                val source = mangaSourceManager.getOrStub(manga.source)
                                mangaDownloadManager.deleteChapters(readDownloaded, manga, source)
                                removedCount += readDownloaded.size
                            }
                        }
                        val animeList = getLibraryAnime.await().distinctBy { it.anime.id }
                        for (lib in animeList) {
                            val anime = lib.anime
                            if (animeDownloadManager.getDownloadCount(anime) <= 0) continue
                            val seenDownloaded = getEpisodesByAnimeId.await(anime.id).filter { ep ->
                                ep.seen && animeDownloadManager.isEpisodeDownloaded(
                                    ep.name,
                                    ep.scanlator,
                                    anime.title,
                                    anime.source,
                                )
                            }
                            if (seenDownloaded.isNotEmpty()) {
                                val source = animeSourceManager.getOrStub(anime.source)
                                animeDownloadManager.deleteEpisodes(seenDownloaded, anime, source)
                                removedCount += seenDownloaded.size
                            }
                        }
                        if (removedCount > 0) {
                            delay(700)
                        }
                        val afterBytes = storageManager.getKnownDownloadsDirectories().sumOf { it.size() }
                        freedBytes = (beforeBytes - afterBytes).coerceAtLeast(0L)
                        sizeRefreshKey += 1
                        succeeded = true
                    } finally {
                        isFreeingSpace = false
                    }
                    if (succeeded) {
                        if (removedCount == 0) {
                            snackbarHostState.showSnackbar(freeSpaceNoneText)
                        } else {
                            snackbarHostState.showSnackbar(
                                context.stringResource(
                                    freeSpaceDoneRes,
                                    Formatter.formatFileSize(context, freedBytes),
                                    removedCount,
                                ),
                            )
                        }
                    }
                }
            }
        }

        val deleteSingleWork: (DownloadedWorkItem) -> Unit = { item ->
            scope.launchIO {
                when (item) {
                    is DownloadedWorkItem.MangaWork -> {
                        val source = mangaSourceManager.getOrStub(item.manga.source)
                        mangaDownloadManager.deleteManga(item.manga, source)
                    }

                    is DownloadedWorkItem.AnimeWork -> {
                        val source = animeSourceManager.getOrStub(item.anime.source)
                        animeDownloadManager.deleteAnime(item.anime, source)
                    }
                }
                delay(500)
                sizeRefreshKey += 1
            }
        }

        // After a delete that timed out, the sweep may still be
        // finishing on disk: keep re-reading the size while this
        // screen is visible until it settles, instead of leaving
        // a stale number under a Failed message.
        var sizeSettling by remember { mutableStateOf(false) }
        LaunchedEffect(sizeSettling) {
            if (!sizeSettling) return@LaunchedEffect
            var stableReads = 0
            var lastBytes = -1L
            repeat(100) {
                delay(3_000)
                val bytes = withIOContext {
                    storageManager.getKnownDownloadsDirectories().sumOf { it.size() }
                }
                downloadBytes = bytes
                if (bytes == lastBytes) {
                    stableReads++
                    if (stableReads >= 2) {
                        sizeSettling = false
                        return@LaunchedEffect
                    }
                } else {
                    stableReads = 0
                    lastBytes = bytes
                }
            }
            sizeSettling = false
        }

        LaunchedEffect(isDeleting) {
            if (!isDeleting) deletingDialogDismissed = false
        }

        // The sweep deletes .nomedia with everything else and
        // recreates it per folder, but process death between
        // the two leaves the folder gallery-visible: recreate
        // the marker on entry wherever it is missing.
        LaunchedEffect(Unit) {
            withIOContext {
                storageManager.getKnownDownloadsDirectories().forEach { dir ->
                    DiskUtil.createNoMediaFile(dir, context.applicationContext)
                }
            }
        }

        // The one verdict every delete path posts: bytes left
        // on disk decide, never the screen's patience.
        suspend fun showDeleteVerdict(remaining: Long?) {
            when {
                remaining == null -> {
                    snackbarHostState.showSnackbar(deleteFailedText)
                }

                remaining == 0L -> {
                    snackbarHostState.showSnackbar(deletedText)
                }

                else -> {
                    snackbarHostState.showSnackbar(
                        context.stringResource(
                            deletePartialRes,
                            Formatter.formatFileSize(context, remaining),
                        ),
                    )
                }
            }
        }

        // Re-entering while a sweep from an earlier visit is
        // still running: join it so the deleting state ends
        // when the sweep does, not never — and post the real
        // verdict when it lands.
        LaunchedEffect(Unit) {
            val running = DownloadsSweep.runningSweep()
            if (running != null) {
                isDeleting = true
                val remaining = running.await()
                sizeRefreshKey += 1
                showDeleteVerdict(remaining)
                isDeleting = false
            }
        }

        val deleteAllDownloads: () -> Unit = {
            isDeleting = true
            deletingDialogDismissed = false
            scope.launchIO {
                // The sweep itself runs in the coordinator's
                // own scope: the blocking delete loop cannot
                // be cancelled by this screen's timeout, so
                // the timeout only bounds how long the screen
                // waits for a verdict — never the deletes.
                // (Round-7 P3-3: the pre-fix timeout path
                // cleared isDeleting while blocking deletes
                // could still be running, letting a second
                // sweep start concurrently; the exact pre-fix
                // lines are unrecoverable after edits.)
                val appContext = context.applicationContext
                val sweep = DownloadsSweep.startOrJoin {
                    try {
                        // Both sweeps delete every title
                        // directory under the shared downloads
                        // root (orphans included); previous
                        // storage locations are swept here
                        // too, and the verdict is the bytes
                        // still on disk across every known
                        // downloads folder. Success only at
                        // zero.
                        mangaDownloadManager.deleteAllDownloadsNow()
                        animeDownloadManager.deleteAllDownloadsNow()
                        // Sweep every known folder, current
                        // one included: re-sweeping it is
                        // harmless, and skipping by position
                        // could orphan a previous location
                        // when no current folder exists. The
                        // sweep deletes the .nomedia marker
                        // with everything else, so recreate it
                        // per folder or the gallery starts
                        // indexing the downloads folder.
                        storageManager.getKnownDownloadsDirectories()
                            .forEach { dir ->
                                dir.listFiles()?.forEach { it.delete() }
                                DiskUtil.createNoMediaFile(dir, appContext)
                            }
                        storageManager.getKnownDownloadsDirectories().sumOf { it.size() }
                    } catch (_: Exception) {
                        null
                    }
                }
                val remaining = withTimeoutOrNull(120_000) { sweep.await() }
                // Whatever happened, the size on screen is
                // re-measured from the folders, never assumed. A
                // timeout with the sweep still active is not a
                // failure verdict: say deleting is still going,
                // keep re-reading until the size settles, and
                // post the real verdict when the sweep lands.
                // isDeleting stays true until the blocking loop
                // actually finishes — the delete button stays
                // disabled and a re-tap joins this same sweep
                // instead of starting a concurrent one.
                sizeRefreshKey += 1
                if (remaining == null && sweep.isActive) {
                    sizeSettling = true
                    snackbarHostState.showSnackbar(deleteStillWorkingText)
                    val finalRemaining = sweep.await()
                    sizeRefreshKey += 1
                    showDeleteVerdict(finalRemaining)
                } else {
                    showDeleteVerdict(remaining)
                }
                isDeleting = false
            }
        }

        val activeQueueCount = mangaQueue.size + animeQueue.size
        val isAnyDownloading = mangaRunning || animeRunning
        val combinedSpeedBytesPerSec = mangaSpeed + animeSpeed

        Scaffold(
            topBar = { scrollBehavior ->
                AppBar(
                    title = stringResource(MR.strings.pref_category_downloads),
                    navigateUp = navigator::pop,
                    scrollBehavior = scrollBehavior,
                )
            },
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        ) { contentPadding ->
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(contentPadding),
                verticalArrangement = Arrangement.spacedBy(VerseSpacing.sectionGap),
            ) {
                item { Spacer(modifier = Modifier.height(VerseSpacing.xs)) }
                if (activeQueueCount > 0) {
                    item(key = "active_queue_card") {
                        Box(
                            modifier = Modifier.padding(horizontal = VerseSpacing.screen),
                        ) {
                            ActiveQueueCard(
                                queueCount = activeQueueCount,
                                isDownloading = isAnyDownloading,
                                speedBytesPerSec = combinedSpeedBytesPerSec,
                                onTogglePause = {
                                    if (isAnyDownloading) {
                                        if (mangaRunning) mangaDownloadManager.pauseDownloads()
                                        if (animeRunning) animeDownloadManager.pauseDownloads()
                                    } else {
                                        if (mangaQueue.isNotEmpty()) mangaDownloadManager.startDownloads()
                                        if (animeQueue.isNotEmpty()) animeDownloadManager.startDownloads()
                                    }
                                },
                                onOpenQueue = { navigator.push(DownloadsTab) },
                            )
                        }
                    }
                }
                item {
                    Surface(
                        shape = RoundedCornerShape(VerseRadius.card),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        modifier = Modifier
                            .padding(horizontal = VerseSpacing.screen)
                            .fillMaxWidth(),
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(VerseSpacing.sm),
                            modifier = Modifier.padding(
                                horizontal = VerseSpacing.xl,
                                vertical = VerseSpacing.xl,
                            ),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Storage,
                                contentDescription = null,
                                tint = verseAccentTextColor(),
                                modifier = Modifier.size(40.dp),
                            )
                            if (downloadBytes < 0L) {
                                CircularProgressIndicator(
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(24.dp),
                                )
                            } else {
                                Text(
                                    text = Formatter.formatFileSize(context, downloadBytes),
                                    style = MaterialTheme.typography.headlineMedium,
                                )
                            }
                            Text(
                                text = stringResource(MR.strings.verse_downloads_used),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            // When nothing is downloaded the empty
                            // state below owns this action; showing
                            // it here too would duplicate the button.
                            if (downloadBytes != 0L || downloadedWorks.isNotEmpty()) {
                                VerseSecondaryButton(
                                    text = stringResource(
                                        MR.strings.verse_downloads_see_titles,
                                    ),
                                    onClick = { navigator.push(DownloadsTab) },
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                    }
                }
                if (downloadedWorks.isNotEmpty()) {
                    item(key = "downloaded_works_header") {
                        SectionHeader(
                            title = stringResource(
                                MR.strings.verse_downloads_downloaded_titles,
                            ),
                            topPadding = VerseSpacing.xs,
                        )
                    }
                    items(
                        items = downloadedWorks,
                        key = { it.key },
                    ) { work ->
                        Box(
                            modifier = Modifier.padding(horizontal = VerseSpacing.screen),
                        ) {
                            DownloadedWorkRow(
                                item = work,
                                masked = contentTier != MangaContentTier.ALL &&
                                    AdultPolicy.hasExplicitTag(work.genre),
                                enabled = !isDeleting && !isFreeingSpace,
                                onClick = {
                                    when (work) {
                                        is DownloadedWorkItem.MangaWork -> {
                                            navigator.push(MangaScreen(work.manga.id))
                                        }

                                        is DownloadedWorkItem.AnimeWork -> {
                                            navigator.push(AnimeScreen(work.anime.id))
                                        }
                                    }
                                },
                                onDeleteClick = { pendingDeleteWork = work },
                            )
                        }
                    }
                } else if (downloadBytes == 0L && activeQueueCount == 0) {
                    // Loaded and truly empty (orphaned bytes with no
                    // library titles keep the old silent layout, since
                    // "No downloads" would contradict the size above).
                    item(key = "downloaded_works_empty") {
                        EmptyState(
                            message = stringResource(MR.strings.information_no_downloads),
                            actionLabel = stringResource(
                                MR.strings.verse_downloads_see_titles,
                            ),
                            onAction = { navigator.push(DownloadsTab) },
                            icon = Icons.Outlined.Download,
                        )
                    }
                }
                item {
                    Surface(
                        shape = RoundedCornerShape(VerseRadius.card),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        modifier = Modifier
                            .padding(horizontal = VerseSpacing.screen)
                            .fillMaxWidth(),
                    ) {
                        Column {
                            DownloadsSwitchRow(
                                icon = Icons.Outlined.Wifi,
                                label = stringResource(MR.strings.verse_downloads_wifi_only),
                                subtitle = stringResource(
                                    MR.strings.verse_downloads_wifi_only_subtitle,
                                ),
                                checked = wifiOnly,
                                onCheckedChange = {
                                    downloadPreferences.downloadOnlyOverWifi().set(it)
                                },
                            )
                            DownloadsEntryRow(
                                icon = Icons.Outlined.Folder,
                                label = stringResource(MR.strings.verse_downloads_location),
                                subtitle = storageLocationText ?: locationLoadingText,
                                onClick = {
                                    try {
                                        pickStorageLocation.launch(null)
                                    } catch (_: ActivityNotFoundException) {
                                        scope.launch {
                                            snackbarHostState.showSnackbar(filePickerErrorText)
                                        }
                                    }
                                },
                                showDivider = false,
                            )
                        }
                    }
                }
                item {
                    Surface(
                        shape = RoundedCornerShape(VerseRadius.card),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        modifier = Modifier
                            .padding(horizontal = VerseSpacing.screen)
                            .fillMaxWidth(),
                    ) {
                        Column {
                            DownloadsEntryRow(
                                icon = Icons.Outlined.CleaningServices,
                                label = stringResource(MR.strings.verse_downloads_free_space),
                                subtitle = stringResource(
                                    MR.strings.verse_downloads_free_space_subtitle,
                                ),
                                enabled = !isDeleting && !isFreeingSpace && downloadBytes > 0L,
                                onClick = { showFreeSpaceConfirm = true },
                                showDivider = true,
                            )
                            DownloadsEntryRow(
                                icon = Icons.Outlined.Delete,
                                label = stringResource(MR.strings.verse_downloads_delete_all),
                                subtitle = stringResource(
                                    MR.strings.verse_downloads_delete_all_subtitle,
                                ),
                                isDestructive = true,
                                enabled = !isDeleting && !isFreeingSpace && downloadBytes > 0L,
                                onClick = { showDeleteConfirm = true },
                                showDivider = false,
                            )
                        }
                    }
                }
                item { Spacer(modifier = Modifier.height(VerseSpacing.lg)) }
            }
        }

        if (showFreeSpaceConfirm) {
            AlertDialog(
                onDismissRequest = { showFreeSpaceConfirm = false },
                text = {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(VerseSpacing.lg),
                        modifier = Modifier.verticalScroll(rememberScrollState()),
                    ) {
                        Text(
                            text = stringResource(MR.strings.verse_downloads_free_space),
                            style = MaterialTheme.typography.headlineSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.semantics { heading() },
                        )
                        Text(stringResource(MR.strings.verse_downloads_free_space_confirm))
                    }
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            showFreeSpaceConfirm = false
                            freeUpSpace()
                        },
                    ) {
                        Text(stringResource(MR.strings.verse_downloads_free_space))
                    }
                },
                dismissButton = {
                    TextButton(
                        onClick = { showFreeSpaceConfirm = false },
                        colors = ButtonDefaults.textButtonColors(
                            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        ),
                    ) {
                        Text(stringResource(MR.strings.verse_cancel))
                    }
                },
            )
        }

        pendingDeleteWork?.let { target ->
            // A masked work stays masked in its delete
            // confirmation; deleting it is still allowed.
            val targetTitle = if (
                contentTier != MangaContentTier.ALL &&
                AdultPolicy.hasExplicitTag(target.genre)
            ) {
                stringResource(MR.strings.verse_work_hidden_title)
            } else {
                target.title
            }
            AlertDialog(
                onDismissRequest = { pendingDeleteWork = null },
                text = {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(VerseSpacing.lg),
                        modifier = Modifier.verticalScroll(rememberScrollState()),
                    ) {
                        Text(
                            text = targetTitle,
                            style = MaterialTheme.typography.headlineSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.semantics { heading() },
                        )
                        Text(
                            stringResource(
                                MR.strings.verse_downloads_delete_work_confirm,
                                targetTitle,
                            ),
                        )
                    }
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            pendingDeleteWork = null
                            deleteSingleWork(target)
                        },
                        colors = ButtonDefaults.textButtonColors(
                            contentColor = MaterialTheme.colorScheme.onErrorContainer,
                        ),
                    ) {
                        Text(stringResource(MR.strings.verse_delete))
                    }
                },
                dismissButton = {
                    TextButton(
                        onClick = { pendingDeleteWork = null },
                        colors = ButtonDefaults.textButtonColors(
                            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        ),
                    ) {
                        Text(stringResource(MR.strings.verse_cancel))
                    }
                },
            )
        }

        if (showDeleteConfirm) {
            AlertDialog(
                onDismissRequest = { showDeleteConfirm = false },
                text = {
                    // The title scrolls with the body instead of
                    // sitting in the dialog's title slot: at
                    // short heights and large font scales the
                    // fixed chrome (title lines plus stacked
                    // buttons) squeezed the text slot to nothing
                    // and clipped the dismiss button. With the
                    // title as the first scroll item the buttons
                    // stay pinned and fully visible, and every
                    // line stays reachable; when everything fits
                    // there is no scroll range.
                    Column(
                        verticalArrangement = Arrangement.spacedBy(VerseSpacing.lg),
                        modifier = Modifier.verticalScroll(rememberScrollState()),
                    ) {
                        Text(
                            text = stringResource(MR.strings.verse_downloads_delete_all),
                            style = MaterialTheme.typography.headlineSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.semantics { heading() },
                        )
                        Text(stringResource(MR.strings.verse_downloads_delete_confirm))
                    }
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            showDeleteConfirm = false
                            deleteAllDownloads()
                        },
                        colors = ButtonDefaults.textButtonColors(
                            contentColor = MaterialTheme.colorScheme.onErrorContainer,
                        ),
                    ) {
                        Text(stringResource(MR.strings.verse_delete))
                    }
                },
                dismissButton = {
                    TextButton(
                        onClick = { showDeleteConfirm = false },
                        colors = ButtonDefaults.textButtonColors(
                            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        ),
                    ) {
                        Text(stringResource(MR.strings.verse_cancel))
                    }
                },
            )
        }

        if (isDeleting && !deletingDialogDismissed) {
            // Dismissible on purpose: the sweep survives exit
            // by design and re-entry rejoins it, so back or an
            // outside tap hides this dialog instead of trapping
            // the user for the whole sweep. Deleting continues.
            AlertDialog(
                onDismissRequest = { deletingDialogDismissed = true },
                confirmButton = {},
                dismissButton = {
                    TextButton(
                        onClick = { deletingDialogDismissed = true },
                        colors = ButtonDefaults.textButtonColors(
                            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        ),
                    ) {
                        Text(stringResource(MR.strings.verse_downloads_deleting_hide))
                    }
                },
                text = {
                    // The dialog's text slot is finite: at short
                    // heights and large font scales the status
                    // line outgrew it. Scrolling the slot keeps
                    // every line reachable; when it fits there
                    // is no scroll range.
                    Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(VerseSpacing.lg),
                        ) {
                            CircularProgressIndicator(
                                color = MaterialTheme.colorScheme.primary,
                            )
                            // Weighted so the status wraps inside
                            // the width the spinner leaves it
                            // instead of painting past the dialog
                            // edge; the scroll slot above bounds
                            // the height.
                            Text(
                                stringResource(MR.strings.verse_downloads_deleting),
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                },
            )
        }
    }
}

@Composable
private fun DownloadsEntryRow(
    icon: ImageVector,
    label: String,
    subtitle: String,
    onClick: () -> Unit,
    isDestructive: Boolean = false,
    enabled: Boolean = true,
    showDivider: Boolean = true,
) {
    val contentColor = when {
        !enabled -> MaterialTheme.colorScheme.onSurfaceVariant
        isDestructive -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.onSurface
    }
    Column {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .semantics(mergeDescendants = true) {
                    contentDescription = "$label. $subtitle"
                    role = Role.Button
                }
                .clickable(enabled = enabled, onClick = onClick)
                .padding(horizontal = VerseSpacing.lg, vertical = VerseSpacing.md),
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(
                        if (isDestructive && enabled) {
                            MaterialTheme.colorScheme.errorContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerHigh
                        },
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (isDestructive && enabled) {
                        MaterialTheme.colorScheme.onErrorContainer
                    } else {
                        contentColor
                    },
                    modifier = Modifier.size(22.dp),
                )
            }
            Spacer(modifier = Modifier.size(VerseSpacing.md))
            // No line caps: the label and subtitle are real
            // content (the location subtitle is a storage path
            // whose tail an ellipsis hid) and must never lose
            // glyphs. The row sits in a LazyColumn item with
            // only a height floor, so it grows.
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.bodyLarge,
                    color = contentColor,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Icon(
                imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (showDivider) {
            DownloadsDivider()
        }
    }
}

@Composable
private fun DownloadsSwitchRow(
    icon: ImageVector,
    label: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Column {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .semantics(mergeDescendants = true) {
                    contentDescription = "$label. $subtitle"
                    role = Role.Switch
                    toggleableState = ToggleableState(checked)
                }
                .clickable { onCheckedChange(!checked) }
                .padding(horizontal = VerseSpacing.lg, vertical = VerseSpacing.md),
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(22.dp),
                )
            }
            Spacer(modifier = Modifier.size(VerseSpacing.md))
            // No line caps: the label and subtitle are real
            // content and must never lose glyphs to an ellipsis
            // (the switch's narrower text slot overflowed the
            // caps at 320dp even at fontScale 1.0). The row sits
            // in a LazyColumn item with only a height floor, so
            // it grows.
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.bodyLarge,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            // The row owns the toggle; the switch only shows state.
            Switch(checked = checked, onCheckedChange = null)
        }
        DownloadsDivider()
    }
}

@Composable
private fun DownloadsDivider() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                start = VerseSpacing.lg + 40.dp + VerseSpacing.md,
                end = VerseSpacing.lg,
            )
            .height(1.dp)
            .background(MaterialTheme.colorScheme.outlineVariant),
    )
}

private sealed interface DownloadedWorkItem {
    val key: String
    val title: String
    val genre: List<String>?
    val downloadCount: Int
    val sizeBytes: Long

    data class MangaWork(
        val manga: Manga,
        override val downloadCount: Int,
        override val sizeBytes: Long,
    ) : DownloadedWorkItem {
        override val key: String = "manga_${manga.id}"
        override val title: String = manga.title
        override val genre: List<String>? = manga.genre
    }

    data class AnimeWork(
        val anime: Anime,
        override val downloadCount: Int,
        override val sizeBytes: Long,
    ) : DownloadedWorkItem {
        override val key: String = "anime_${anime.id}"
        override val title: String = anime.title
        override val genre: List<String>? = anime.genre
    }
}

@Composable
private fun ActiveQueueCard(
    queueCount: Int,
    isDownloading: Boolean,
    speedBytesPerSec: Long,
    onTogglePause: () -> Unit,
    onOpenQueue: () -> Unit,
) {
    val context = LocalContext.current
    val statusText = if (isDownloading) {
        stringResource(MR.strings.verse_dl_sheet_downloading, queueCount)
    } else {
        stringResource(MR.strings.verse_dl_sheet_paused)
    }
    val speedText = if (isDownloading && speedBytesPerSec > 0L) {
        "${Formatter.formatShortFileSize(context, speedBytesPerSec)}/s"
    } else {
        null
    }
    Surface(
        shape = RoundedCornerShape(VerseRadius.card),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpenQueue),
    ) {
        Column(
            modifier = Modifier.padding(VerseSpacing.lg),
            verticalArrangement = Arrangement.spacedBy(VerseSpacing.sm),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(VerseSpacing.md),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Download,
                    contentDescription = null,
                    tint = verseAccentTextColor(),
                    modifier = Modifier.size(22.dp),
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(MR.strings.verse_downloads_active_queue),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = listOfNotNull(statusText, speedText).joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(onClick = onTogglePause) {
                    Icon(
                        imageVector = if (isDownloading) {
                            Icons.Outlined.Pause
                        } else {
                            Icons.Outlined.PlayArrow
                        },
                        contentDescription = stringResource(
                            if (isDownloading) MR.strings.action_pause else MR.strings.action_resume,
                        ),
                        tint = verseAccentTextColor(),
                    )
                }
            }
            if (isDownloading) {
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.dp)
                        .clip(RoundedCornerShape(VerseRadius.pill)),
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
    }
}

@Composable
private fun DownloadedWorkRow(
    item: DownloadedWorkItem,
    masked: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    onDeleteClick: () -> Unit,
) {
    val context = LocalContext.current
    val formattedSize = remember(item.sizeBytes) {
        Formatter.formatShortFileSize(context, item.sizeBytes.coerceAtLeast(0L))
    }
    Surface(
        shape = RoundedCornerShape(VerseRadius.card),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier
            .fillMaxWidth()
            // Masked explicit work: opening disabled, the
            // delete button below stays enabled.
            .clickable(enabled = enabled && !masked, onClick = onClick),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(VerseSpacing.md),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = VerseSpacing.md, vertical = VerseSpacing.sm),
        ) {
            if (masked) {
                Box(
                    modifier = Modifier
                        .width(44.dp)
                        .aspectRatio(2f / 3f)
                        .clip(RoundedCornerShape(VerseRadius.cover))
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Outlined.VisibilityOff,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                }
            } else {
                ItemCover.Book(
                    data = when (item) {
                        is DownloadedWorkItem.MangaWork -> item.manga.asMangaCover()
                        is DownloadedWorkItem.AnimeWork -> item.anime.asAnimeCover()
                    },
                    modifier = Modifier.width(44.dp),
                    shape = RoundedCornerShape(VerseRadius.cover),
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (masked) {
                        stringResource(MR.strings.verse_work_hidden_title)
                    } else {
                        item.title
                    },
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = stringResource(
                        MR.strings.verse_downloads_work_meta,
                        item.downloadCount,
                        formattedSize,
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            IconButton(
                onClick = onDeleteClick,
                enabled = enabled,
            ) {
                Icon(
                    imageVector = Icons.Outlined.Delete,
                    contentDescription = stringResource(MR.strings.verse_delete),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/**
 * Owns the delete-all sweep outside any composition. The
 * sweep's delete calls block on storage IO and ignore
 * coroutine cancellation, so a screen timeout must never be
 * mistaken for the sweep finishing: [startOrJoin] hands back
 * the one running sweep (a second caller joins it instead of
 * deleting concurrently), and the sweep ends only when its
 * blocking loop actually returns.
 */
private object DownloadsSweep {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var running: Deferred<Long?>? = null

    val isRunning: Boolean
        get() = running?.isActive == true

    /** The sweep already in flight, for a re-entered screen to join. */
    fun runningSweep(): Deferred<Long?>? {
        val current = running
        return if (current != null && current.isActive) current else null
    }

    fun startOrJoin(block: suspend () -> Long?): Deferred<Long?> {
        synchronized(this) {
            val current = running
            if (current != null && current.isActive) return current
            val started = scope.async { block() }
            running = started
            return started
        }
    }
}

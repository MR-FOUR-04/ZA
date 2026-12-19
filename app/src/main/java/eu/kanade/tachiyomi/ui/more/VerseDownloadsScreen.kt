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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import com.hippo.unifile.UniFile
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.more.settings.screen.SettingsDataScreen
import eu.kanade.presentation.theme.VerseRadius
import eu.kanade.presentation.theme.VerseSpacing
import eu.kanade.presentation.theme.components.VerseSecondaryButton
import eu.kanade.presentation.theme.verseGoldTextColor
import eu.kanade.presentation.util.Screen
import eu.kanade.tachiyomi.data.download.anime.AnimeDownloadManager
import eu.kanade.tachiyomi.data.download.manga.MangaDownloadManager
import eu.kanade.tachiyomi.ui.download.DownloadsTab
import eu.kanade.tachiyomi.util.size
import eu.kanade.tachiyomi.util.storage.DiskUtil
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import tachiyomi.core.common.i18n.stringResource
import tachiyomi.core.common.util.lang.launchIO
import tachiyomi.core.common.util.lang.withIOContext
import tachiyomi.domain.download.service.DownloadPreferences
import tachiyomi.domain.storage.service.StorageManager
import tachiyomi.domain.storage.service.StoragePreferences
import tachiyomi.i18n.MR
import tachiyomi.i18n.file_picker_error
import tachiyomi.i18n.pref_category_downloads
import tachiyomi.i18n.verse_cancel
import tachiyomi.i18n.verse_delete
import tachiyomi.i18n.verse_downloads_delete_all
import tachiyomi.i18n.verse_downloads_delete_all_subtitle
import tachiyomi.i18n.verse_downloads_delete_confirm
import tachiyomi.i18n.verse_downloads_delete_failed
import tachiyomi.i18n.verse_downloads_delete_partial
import tachiyomi.i18n.verse_downloads_delete_still_working
import tachiyomi.i18n.verse_downloads_deleted
import tachiyomi.i18n.verse_downloads_deleting
import tachiyomi.i18n.verse_downloads_deleting_hide
import tachiyomi.i18n.verse_downloads_location
import tachiyomi.i18n.verse_downloads_location_app_folder
import tachiyomi.i18n.verse_downloads_location_loading
import tachiyomi.i18n.verse_downloads_see_titles
import tachiyomi.i18n.verse_downloads_used
import tachiyomi.i18n.verse_downloads_wifi_only
import tachiyomi.i18n.verse_downloads_wifi_only_subtitle
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.i18n.stringResource
import tachiyomi.presentation.core.util.collectAsState
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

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
        var isDeleting by remember { mutableStateOf(DownloadsSweep.isRunning) }
        // The deleting dialog can be hidden without stopping
        // the sweep; it returns on the next delete. Saveable,
        // so a rotation mid-sweep does not reshow a dialog
        // the user already hid.
        var deletingDialogDismissed by rememberSaveable { mutableStateOf(false) }
        var showDeleteConfirm by remember { mutableStateOf(false) }
        var sizeRefreshKey by remember { mutableStateOf(0) }
        val deletedText = stringResource(MR.strings.verse_downloads_deleted)
        val deleteFailedText = stringResource(MR.strings.verse_downloads_delete_failed)
        val deleteStillWorkingText = stringResource(
            MR.strings.verse_downloads_delete_still_working,
        )
        val deletePartialRes = MR.strings.verse_downloads_delete_partial

        // Measured from the downloads folders themselves — the
        // same source the delete verdict re-reads — so orphaned
        // downloads count too, including ones left in a previous
        // storage location, and a cold start never shows a stale
        // zero from an empty cache. Re-measured on re-entry and
        // whenever the location changes.
        LaunchedEffect(sizeRefreshKey, storageDir) {
            downloadBytes = withIOContext {
                storageManager.getKnownDownloadsDirectories().sumOf { it.size() }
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
                    .padding(contentPadding)
                    .padding(horizontal = VerseSpacing.screen),
                verticalArrangement = Arrangement.spacedBy(VerseSpacing.sectionGap),
            ) {
                item { Spacer(modifier = Modifier.height(VerseSpacing.xs)) }
                item {
                    Surface(
                        shape = RoundedCornerShape(VerseRadius.card),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        modifier = Modifier.fillMaxWidth(),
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
                                tint = verseGoldTextColor(),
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
                            VerseSecondaryButton(
                                text = stringResource(MR.strings.verse_downloads_see_titles),
                                onClick = { navigator.push(DownloadsTab) },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
                item {
                    Surface(
                        shape = RoundedCornerShape(VerseRadius.card),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        modifier = Modifier.fillMaxWidth(),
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
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        DownloadsEntryRow(
                            icon = Icons.Outlined.Delete,
                            label = stringResource(MR.strings.verse_downloads_delete_all),
                            subtitle = stringResource(
                                MR.strings.verse_downloads_delete_all_subtitle,
                            ),
                            isDestructive = true,
                            enabled = !isDeleting && downloadBytes > 0L,
                            onClick = { showDeleteConfirm = true },
                            showDivider = false,
                        )
                    }
                }
                item { Spacer(modifier = Modifier.height(VerseSpacing.lg)) }
            }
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

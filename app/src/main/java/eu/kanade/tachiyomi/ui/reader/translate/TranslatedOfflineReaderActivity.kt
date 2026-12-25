package eu.kanade.tachiyomi.ui.reader.translate

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material.icons.outlined.SwapVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import eu.kanade.presentation.theme.TachiyomiTheme
import eu.kanade.tachiyomi.ui.base.activity.BaseActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import tachiyomi.i18n.MR
import tachiyomi.i18n.action_ok
import tachiyomi.i18n.verse_translate_offline_missing
import tachiyomi.presentation.core.i18n.stringResource
import java.io.File

/**
 * Offline reader for a downloaded translated chapter: plain sorted
 * .jpg page files from a local directory, no network involved, so it
 * works in airplane mode. Vertical scroll and paged modes, pinch
 * zoom per page.
 */
class TranslatedOfflineReaderActivity : BaseActivity() {

    companion object {
        private const val EXTRA_DIR_PATH = "dir_path"
        private const val EXTRA_TITLE = "title"
        private const val EXTRA_CHAPTER_NAME = "chapter_name"

        fun newIntent(
            context: Context,
            dirPath: String,
            title: String,
            chapterName: String,
        ): Intent {
            return Intent(context, TranslatedOfflineReaderActivity::class.java).apply {
                putExtra(EXTRA_DIR_PATH, dirPath)
                putExtra(EXTRA_TITLE, title)
                putExtra(EXTRA_CHAPTER_NAME, chapterName)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        registerSecureActivity(this)
        super.onCreate(savedInstanceState)

        val dirPath = intent.extras?.getString(EXTRA_DIR_PATH).orEmpty()
        val title = intent.extras?.getString(EXTRA_TITLE).orEmpty()
        val chapterName = intent.extras?.getString(EXTRA_CHAPTER_NAME).orEmpty()

        setContent {
            TachiyomiTheme {
                // Directory listing/sorting is file IO: off the main
                // thread, with a loading state until it lands (null),
                // distinct from a genuinely missing download (empty).
                val pages by produceState<List<File>?>(initialValue = null, dirPath) {
                    value = withContext(Dispatchers.IO) { pageFiles(dirPath) }
                }
                val loadedPages = pages
                if (loadedPages == null) {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator()
                    }
                } else {
                    OfflineReaderContent(
                        title = title,
                        chapterName = chapterName,
                        pages = loadedPages,
                        onBack = ::finish,
                    )
                }
            }
        }
    }

    private fun pageFiles(dirPath: String): List<File> {
        if (dirPath.isBlank()) return emptyList()
        val dir = File(dirPath)
        if (!dir.isDirectory) return emptyList()
        return runCatching {
            dir.listFiles()
                .orEmpty()
                .filter {
                    it.isFile && (
                        it.extension.equals("jpg", true) ||
                            it.extension.equals("jpeg", true)
                        )
                }
                .sortedWith(compareBy(naturalNameComparator) { it.name })
        }.getOrDefault(emptyList())
    }
}

/** Natural ordering so page2 sorts before page10 even unpadded. */
private val naturalNameComparator = Comparator<String> { a, b ->
    val chunkA = a.chunkedByDigits()
    val chunkB = b.chunkedByDigits()
    var result = 0
    for (i in 0 until minOf(chunkA.size, chunkB.size)) {
        val x = chunkA[i]
        val y = chunkB[i]
        result = if (x.first().isDigit() && y.first().isDigit()) {
            x.toLongOrNull()?.compareTo(y.toLongOrNull() ?: 0L)
                ?: x.compareTo(y, ignoreCase = true)
        } else {
            x.compareTo(y, ignoreCase = true)
        }
        if (result != 0) break
    }
    if (result != 0) result else chunkA.size.compareTo(chunkB.size)
}

private fun String.chunkedByDigits(): List<String> {
    if (isEmpty()) return listOf(this)
    val chunks = mutableListOf<String>()
    var start = 0
    for (i in 1 until length) {
        if (this[i].isDigit() != this[start].isDigit()) {
            chunks += substring(start, i)
            start = i
        }
    }
    chunks += substring(start)
    return chunks
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun OfflineReaderContent(
    title: String,
    chapterName: String,
    pages: List<File>,
    onBack: () -> Unit,
) {
    if (pages.isEmpty()) {
        AlertDialog(
            onDismissRequest = onBack,
            text = { Text(stringResource(MR.strings.verse_translate_offline_missing)) },
            confirmButton = {
                Button(onClick = onBack) {
                    Text(stringResource(MR.strings.action_ok))
                }
            },
        )
        return
    }

    var paged by rememberSaveable { mutableStateOf(false) }
    var currentPage by rememberSaveable { mutableIntStateOf(0) }
    var pendingPage by remember { mutableStateOf<Int?>(null) }
    val listState = rememberLazyListState()
    val pagerState = rememberPagerState { pages.size }

    LaunchedEffect(paged) {
        pendingPage?.let { target ->
            if (paged) {
                pagerState.scrollToPage(target)
            } else {
                listState.scrollToItem(target)
            }
            pendingPage = null
        }
    }
    LaunchedEffect(paged, listState, pagerState) {
        snapshotFlow {
            if (paged) pagerState.currentPage else listState.firstVisibleItemIndex
        }.collect { currentPage = it }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (chapterName.isNotBlank()) {
                            Text(
                                text = chapterName,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = null,
                        )
                    }
                },
                actions = {
                    IconButton(
                        onClick = {
                            pendingPage = currentPage
                            paged = !paged
                        },
                    ) {
                        Icon(
                            imageVector = if (paged) {
                                Icons.Outlined.SwapVert
                            } else {
                                Icons.Outlined.SwapHoriz
                            },
                            contentDescription = null,
                        )
                    }
                },
            )
        },
    ) { contentPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(contentPadding),
        ) {
            if (paged) {
                HorizontalPager(
                    state = pagerState,
                    modifier = Modifier.fillMaxSize(),
                ) { page ->
                    ZoomablePage(
                        file = pages[page],
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                ) {
                    itemsIndexed(pages, key = { _, file -> file.path }) { _, file ->
                        ZoomablePage(
                            file = file,
                            contentScale = ContentScale.FillWidth,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
            Surface(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 16.dp),
                shape = MaterialTheme.shapes.small,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
            ) {
                Text(
                    text = "${currentPage + 1}/${pages.size}",
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                )
            }
        }
    }
}

@Composable
private fun ZoomablePage(
    file: File,
    contentScale: ContentScale,
    modifier: Modifier = Modifier,
) {
    var scale by remember(file.path) { mutableFloatStateOf(1f) }
    var offset by remember(file.path) { mutableStateOf(Offset.Zero) }
    val transformState = rememberTransformableState { zoomChange, panChange, _ ->
        scale = (scale * zoomChange).coerceIn(1f, 5f)
        offset = if (scale > 1f) offset + panChange else Offset.Zero
    }
    AsyncImage(
        model = file,
        contentDescription = null,
        contentScale = contentScale,
        modifier = modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                translationX = offset.x
                translationY = offset.y
            }
            .transformable(transformState, canPan = { scale > 1f }),
    )
}

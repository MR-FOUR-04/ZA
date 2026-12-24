package eu.kanade.tachiyomi.ui.reader.loader

import android.content.Context
import eu.kanade.tachiyomi.data.download.manga.MangaDownloadManager
import eu.kanade.tachiyomi.data.download.manga.MangaDownloadProvider
import eu.kanade.tachiyomi.source.MangaSource
import eu.kanade.tachiyomi.source.online.HttpSource
import eu.kanade.tachiyomi.ui.reader.model.ReaderChapter
import eu.kanade.tachiyomi.ui.reader.setting.ReaderPreferences
import kotlinx.coroutines.CancellationException
import logcat.LogPriority
import mihon.core.archive.archiveReader
import mihon.core.archive.epubReader
import tachiyomi.core.common.i18n.stringResource
import tachiyomi.core.common.util.lang.withIOContext
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.entries.manga.model.Manga
import tachiyomi.domain.source.manga.model.StubMangaSource
import tachiyomi.i18n.MR
import tachiyomi.i18n.loader_not_implemented_error
import tachiyomi.i18n.page_list_empty_error
import tachiyomi.i18n.source_not_installed
import tachiyomi.source.local.entries.manga.LocalMangaSource
import tachiyomi.source.local.io.Format
import uy.kohesive.injekt.injectLazy

/**
 * Loader used to retrieve the [PageLoader] for a given chapter.
 */
class ChapterLoader(
    private val context: Context,
    private val downloadManager: MangaDownloadManager,
    private val downloadProvider: MangaDownloadProvider,
    private val manga: Manga,
    private val source: MangaSource,
) {

    private val readerPreferences: ReaderPreferences by injectLazy()

    /**
     * Assigns the chapter's page loader and loads the its pages. Returns immediately if the chapter
     * is already loaded.
     */
    suspend fun loadChapter(chapter: ReaderChapter) {
        if (chapterIsReady(chapter)) {
            return
        }

        chapter.state = ReaderChapter.State.Loading
        withIOContext {
            logcat { "Loading pages for ${chapter.chapter.name}" }
            try {
                var loader = getPageLoader(chapter)
                chapter.pageLoader = loader

                val pages = try {
                    loader.getPages()
                } catch (e: Throwable) {
                    if (e is CancellationException) throw e
                    // A corrupt/partial download must not dead-end the chapter
                    // when the online source can still serve it.
                    if (loader is DownloadPageLoader && source is HttpSource) {
                        logcat(LogPriority.WARN, e) { "Downloaded chapter unreadable, falling back to online source" }
                        loader.recycle()
                        loader = HttpPageLoader(chapter, source)
                        chapter.pageLoader = loader
                        loader.getPages()
                    } else {
                        throw e
                    }
                }.let { loaded ->
                    if (loaded.isEmpty() && loader is DownloadPageLoader && source is HttpSource) {
                        loader.recycle()
                        loader = HttpPageLoader(chapter, source)
                        chapter.pageLoader = loader
                        loader.getPages()
                    } else {
                        loaded
                    }
                }.onEach { it.chapter = chapter }
                if (pages.isEmpty()) {
                    throw Exception(context.stringResource(MR.strings.page_list_empty_error))
                }

                // If the chapter is partially read, set the starting page to the last the user read
                // otherwise use the requested page.
                if (!chapter.chapter.read || readerPreferences.preserveReadingPosition().get()) {
                    chapter.requestedPage = chapter.chapter.last_page_read
                }
                // Saved position can outlive a re-uploaded chapter with fewer
                // pages; never hand the viewer an out-of-range target.
                chapter.requestedPage = chapter.requestedPage.coerceIn(0, pages.lastIndex)

                chapter.state = ReaderChapter.State.Loaded(pages)
            } catch (e: Throwable) {
                chapter.state = ReaderChapter.State.Error(e)
                throw e
            }
        }
    }

    /**
     * Checks [chapter] to be loaded based on present pages and loader in addition to state.
     */
    private fun chapterIsReady(chapter: ReaderChapter): Boolean {
        return chapter.state is ReaderChapter.State.Loaded && chapter.pageLoader != null
    }

    /**
     * Returns the page loader to use for this [chapter].
     */
    private fun getPageLoader(chapter: ReaderChapter): PageLoader {
        val dbChapter = chapter.chapter
        val isDownloaded = downloadManager.isChapterDownloaded(
            dbChapter.name,
            dbChapter.scanlator,
            manga.title,
            manga.source,
            skipCache = true,
        )
        return when {
            isDownloaded -> DownloadPageLoader(
                chapter,
                manga,
                source,
                downloadManager,
                downloadProvider,
            )

            source is LocalMangaSource -> source.getFormat(chapter.chapter).let { format ->
                when (format) {
                    is Format.Directory -> DirectoryPageLoader(format.file)
                    is Format.Archive -> ArchivePageLoader(format.file.archiveReader(context))
                    is Format.Epub -> EpubPageLoader(format.file.epubReader(context))
                }
            }

            source is HttpSource -> HttpPageLoader(chapter, source)

            source is StubMangaSource -> error(
                context.stringResource(MR.strings.source_not_installed, source.toString()),
            )

            else -> error(context.stringResource(MR.strings.loader_not_implemented_error))
        }
    }
}

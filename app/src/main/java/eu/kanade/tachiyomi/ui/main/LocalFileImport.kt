package eu.kanade.tachiyomi.ui.main

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import tachiyomi.domain.storage.service.StorageManager
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

/**
 * Opening a .cbz/.epub/video file from another app (file
 * manager, chat attachment, browser download) previously had
 * no intent filter at all, so Verse never appeared as an
 * option. The file is copied into the matching local source
 * folder as `<title>/<file>`, which is exactly the layout the
 * local manga/anime sources scan, and the title is returned
 * so the caller can open search for it. Copying (instead of
 * holding the transient content:// grant) means the work
 * stays readable after the sending app revokes access.
 */
object LocalFileImport {

    private val mangaExtensions = setOf("cbz", "cbr", "cb7", "cbt", "zip", "rar", "7z", "tar", "epub")
    private val animeExtensions = setOf(
        "avi", "flv", "m4v", "mkv", "mov", "mp4", "mpeg", "mpg", "ts", "webm", "wmv",
    )

    fun isImportable(uri: Uri?, mimeType: String?): Boolean {
        val extension = uri?.lastPathSegment
            ?.substringAfterLast('.', "")
            ?.lowercase()
            .orEmpty()
        return extension in mangaExtensions ||
            extension in animeExtensions ||
            mimeType?.startsWith("video/") == true ||
            mimeType == "application/epub+zip" ||
            mimeType == "application/vnd.comicbook+zip" ||
            mimeType == "application/x-cbz"
    }

    /**
     * Copies [uri] into the local source. Returns the work
     * title (file name without extension) on success, null on
     * any failure. Blocking IO: call off the main thread.
     */
    fun import(context: Context, uri: Uri, mimeType: String?): String? {
        return runCatching {
            val displayName = queryDisplayName(context, uri)
                ?: uri.lastPathSegment?.substringAfterLast('/')
                ?: return null
            val extension = displayName.substringAfterLast('.', "").lowercase()
            val isAnime = extension in animeExtensions ||
                (extension !in mangaExtensions && mimeType?.startsWith("video/") == true)
            if (!isAnime && extension !in mangaExtensions) return null

            val title = displayName.substringBeforeLast('.')
                .replace(Regex("[/\\\\:*?\"<>|]"), " ")
                .trim()
                .ifBlank { return null }
            val safeFileName = displayName.replace(Regex("[/\\\\:*?\"<>|]"), " ").trim()

            val storageManager = Injekt.get<StorageManager>()
            val baseDir = if (isAnime) {
                storageManager.getLocalAnimeSourceDirectory()
            } else {
                storageManager.getLocalMangaSourceDirectory()
            } ?: return null
            val workDir = baseDir.findFile(title)
                ?: baseDir.createDirectory(title)
                ?: return null

            val existing = workDir.findFile(safeFileName)
            val sourceSize = querySize(context, uri)
            if (existing != null && sourceSize > 0 && existing.length() == sourceSize) {
                return title
            }
            val target = existing ?: workDir.createFile(safeFileName) ?: return null
            val input = context.contentResolver.openInputStream(uri) ?: return null
            input.use { stream ->
                target.openOutputStream().use { output ->
                    stream.copyTo(output)
                }
            }
            title
        }.getOrNull()
    }

    private fun queryDisplayName(context: Context, uri: Uri): String? {
        if (uri.scheme == "file") {
            return uri.lastPathSegment?.substringAfterLast('/')
        }
        return context.contentResolver
            .query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor ->
                val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (index >= 0 && cursor.moveToFirst()) cursor.getString(index) else null
            }
    }

    private fun querySize(context: Context, uri: Uri): Long {
        if (uri.scheme == "file") return -1L
        return context.contentResolver
            .query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)
            ?.use { cursor ->
                val index = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (index >= 0 && cursor.moveToFirst() && !cursor.isNull(index)) {
                    cursor.getLong(index)
                } else {
                    -1L
                }
            } ?: -1L
    }
}

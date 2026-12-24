package eu.kanade.tachiyomi.data.cache

import android.content.Context
import android.text.format.Formatter
import coil3.disk.DiskCache
import coil3.disk.directory
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.util.storage.DiskUtil
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import logcat.LogPriority
import okhttp3.Response
import okio.buffer
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.items.chapter.model.Chapter
import java.io.File
import java.io.IOException

/**
 * Class used to create chapter cache
 * For each image in a chapter a file is created
 * For each chapter a Json list is created and converted to a file.
 * Entries are keyed by the md5 of the chapter key or image url and
 * stored in a Coil [DiskCache] capped at [PARAMETER_CACHE_SIZE].
 *
 * @param context the application context.
 * @constructor creates an instance of the chapter cache.
 */
class ChapterCache(
    private val context: Context,
    private val json: Json,
) {

    /** Cache class used for cache management. */
    private val diskCache = DiskCache.Builder()
        .directory(File(context.cacheDir, "chapter_disk_cache"))
        .maxSizeBytes(PARAMETER_CACHE_SIZE)
        .build()

    /**
     * Returns directory of cache.
     */
    private val cacheDir: File = diskCache.directory.toFile()

    /**
     * Returns real size of directory.
     */
    private val realSize: Long
        get() = DiskUtil.getDirectorySize(cacheDir)

    /**
     * Returns real size of directory in human readable format.
     */
    val readableSize: String
        get() = Formatter.formatFileSize(context, realSize)

    /**
     * Get page list from cache.
     *
     * @param chapter the chapter.
     * @return the list of pages.
     */
    fun getPageListFromCache(chapter: Chapter): List<Page> {
        // Get the key for the chapter.
        val key = DiskUtil.hashKeyForDisk(getKey(chapter))

        // Convert JSON string to list of objects. Throws an exception if snapshot is null
        return diskCache.openSnapshot(key)?.use { snapshot ->
            val cachedValue = diskCache.fileSystem.source(snapshot.data).buffer().use { it.readUtf8() }
            json.decodeFromString(cachedValue)
        } ?: throw IOException("Page list not in cache")
    }

    /**
     * Add page list to disk cache.
     *
     * @param chapter the chapter.
     * @param pages list of pages.
     */
    fun putPageListToCache(chapter: Chapter, pages: List<Page>) {
        // Convert list of pages to json string.
        val cachedValue = json.encodeToString(pages)

        // Initialize the editor (edits the values for an entry).
        var editor: DiskCache.Editor? = null
        var committed = false

        try {
            // Get editor from md5 key.
            val key = DiskUtil.hashKeyForDisk(getKey(chapter))
            editor = diskCache.openEditor(key) ?: return

            // Write chapter urls to cache. The metadata value is
            // unused by this cache but must be created for the
            // entry to commit.
            diskCache.fileSystem.sink(editor.data).buffer().use {
                it.writeUtf8(cachedValue)
                it.flush()
            }
            diskCache.fileSystem.sink(editor.metadata).close()

            editor.commit()
            committed = true
        } catch (e: Exception) {
            logcat(LogPriority.WARN, e) { "Failed to put page list to cache" }
            // Ignore.
        } finally {
            if (!committed) {
                // Coil's abort throws once the editor is closed
                // (for example when commit already aborted
                // internally); the previous abortUnlessCommitted
                // never did, so ignore that case.
                runCatching { editor?.abort() }
            }
        }
    }

    /**
     * Returns true if image is in cache.
     *
     * @param imageUrl url of image.
     * @return true if in cache otherwise false.
     */
    fun isImageInCache(imageUrl: String): Boolean {
        return try {
            diskCache.openSnapshot(DiskUtil.hashKeyForDisk(imageUrl))?.use { true } ?: false
        } catch (e: IOException) {
            false
        }
    }

    /**
     * Get image file from url.
     *
     * @param imageUrl url of image.
     * @return path of image.
     */
    fun getImageFile(imageUrl: String): File {
        // Get file from md5 key. The snapshot is closed before
        // returning, so the entry may be evicted afterwards and
        // the file may vanish; the previous implementation
        // returned a bare path with the same race, and callers
        // already treat a missing file as a cache miss.
        val key = DiskUtil.hashKeyForDisk(imageUrl)
        val cachedFile = try {
            diskCache.openSnapshot(key)?.use { it.data.toFile() }
        } catch (e: IOException) {
            null
        }
        return cachedFile ?: File(cacheDir, "$key.0")
    }

    /**
     * Removes a cached image, e.g. when its bytes turned out corrupt or not an
     * image at all, so the next load downloads it again instead of serving
     * the same broken bytes forever.
     */
    fun removeImage(imageUrl: String) {
        try {
            diskCache.remove(DiskUtil.hashKeyForDisk(imageUrl))
        } catch (e: Exception) {
            logcat(LogPriority.WARN, e) { "Failed to remove cached image" }
        }
    }

    /**
     * Add image to cache.
     *
     * @param imageUrl url of image.
     * @param response http response from page.
     * @throws IOException image error.
     */
    @Throws(IOException::class)
    fun putImageToCache(imageUrl: String, response: Response) {
        // Never cache a non-image body (HTML challenge/error page, empty
        // reply): it would decode-fail on every open and the cached copy
        // would suppress any re-download. Content-Type alone is not trusted
        // either way; known image signatures also pass, since some CDNs
        // serve images as application/octet-stream.
        val contentType = response.header("Content-Type")?.substringBefore(';')?.trim()?.lowercase()
        val head = try {
            response.peekBody(16).bytes()
        } catch (e: Exception) {
            ByteArray(0)
        }
        if (head.isEmpty() || (contentType?.startsWith("image/") != true && !hasImageSignature(head))) {
            response.body.close()
            throw IOException("Response is not an image (Content-Type: ${contentType ?: "none"})")
        }
        // Initialize editor (edits the values for an entry).
        var editor: DiskCache.Editor? = null
        var committed = false

        try {
            // Get editor from md5 key.
            val key = DiskUtil.hashKeyForDisk(imageUrl)
            editor = diskCache.openEditor(key) ?: throw IOException("Unable to edit key")

            // Get sink and write image with Okio. The metadata
            // value is unused by this cache but must be created
            // for the entry to commit.
            diskCache.fileSystem.sink(editor.data).buffer().use { sink ->
                response.body.source().use { source ->
                    sink.writeAll(source)
                }
                sink.flush()
            }
            diskCache.fileSystem.sink(editor.metadata).close()

            editor.commit()
            committed = true
        } finally {
            response.body.close()
            if (!committed) {
                // See putPageListToCache: aborting a closed
                // editor throws, abortUnlessCommitted did not.
                runCatching { editor?.abort() }
            }
        }
    }

    fun clear(): Int {
        // Coil stores each entry as a metadata file ("<key>.0")
        // and a data file ("<key>.1") plus a journal; count the
        // data files to report how many entries were removed.
        val deletedFiles = cacheDir.listFiles()?.count { it.name.endsWith(".1") } ?: 0
        diskCache.clear()
        return deletedFiles
    }

    private fun hasImageSignature(head: ByteArray): Boolean {
        fun startsWith(vararg bytes: Int): Boolean =
            head.size >= bytes.size && bytes.indices.all { head[it] == bytes[it].toByte() }
        fun asciiAt(offset: Int, text: String): Boolean =
            head.size >= offset + text.length &&
                text.indices.all { head[offset + it] == text[it].code.toByte() }

        return startsWith(0xFF, 0xD8, 0xFF) || // JPEG
            startsWith(0x89, 0x50, 0x4E, 0x47) || // PNG
            asciiAt(0, "GIF8") || // GIF
            (asciiAt(0, "RIFF") && asciiAt(8, "WEBP")) || // WebP
            asciiAt(0, "BM") || // BMP
            asciiAt(4, "ftyp") || // AVIF / HEIF / MP4-family stills
            startsWith(0xFF, 0x0A) || // JPEG XL codestream
            startsWith(0x49, 0x49, 0x2A, 0x00) || // TIFF little-endian
            startsWith(0x4D, 0x4D, 0x00, 0x2A) // TIFF big-endian
    }

    private fun getKey(chapter: Chapter): String {
        return "${chapter.mangaId}${chapter.url}"
    }
}

/** The maximum number of bytes this cache should use to store.  */
private const val PARAMETER_CACHE_SIZE = 100L * 1024 * 1024

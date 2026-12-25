package eu.kanade.tachiyomi.ui.reader.enhance

import android.content.Context
import tachiyomi.domain.enhance.EnhanceLogic
import tachiyomi.domain.enhance.EnhanceMode
import java.io.File
import java.security.MessageDigest
import java.util.UUID

/** Truthful record of what produced a cached page (sidecar metadata). */
data class EnhanceCacheMeta(
    val appliedModes: Set<EnhanceMode>,
    val alreadyColor: Boolean,
)

/**
 * Disk cache for processed page images: `filesDir/enhance-cache/<key>.jpg`
 * plus a `<key>.meta` sidecar recording the modes that actually applied
 * (a partial enhance-only result under a colorize key must never claim
 * COLORIZE) and whether colorize was skipped as already-color.
 *
 * Keys are opaque; anything not filename-safe is hashed so a key can never
 * escape the cache dir. Writes go through temp file + rename. Eviction is
 * LRU by last-modified time down to [EnhanceLogic.CACHE_LIMIT_BYTES];
 * orphan sidecars and stale temp files are pruned with it.
 *
 * All functions are blocking file IO; call them off the main thread.
 */
class EnhanceCache(context: Context) {

    private val dir: File = File(context.applicationContext.filesDir, DIR_NAME)

    init {
        runCatching { pruneTempFiles() }
    }

    /** Returns the cached file for [key], touching it for LRU, or null. */
    fun get(key: String): File? {
        val file = fileFor(key)
        if (!file.isFile || file.length() == 0L) return null
        runCatching { file.setLastModified(System.currentTimeMillis()) }
        return file
    }

    /** Sidecar metadata for [key], or null when missing/unparseable. */
    fun getMeta(key: String): EnhanceCacheMeta? {
        val file = metaFor(key)
        if (!file.isFile) return null
        return runCatching {
            val lines = file.readText().lines()
            val modes = lines.getOrNull(0).orEmpty()
                .split(',')
                .mapNotNull { name ->
                    EnhanceMode.entries.firstOrNull { it.name == name.trim() }
                }
                .toSet()
            EnhanceCacheMeta(
                appliedModes = modes,
                alreadyColor = lines.getOrNull(1)?.trim() == "1",
            )
        }.getOrNull()
    }

    fun contains(key: String): Boolean {
        val file = fileFor(key)
        return file.isFile && file.length() > 0L && getMeta(key) != null
    }

    /** Removes one entry (image + sidecar), e.g. a corrupt cache hit. */
    fun evict(key: String) {
        runCatching { fileFor(key).delete() }
        runCatching { metaFor(key).delete() }
    }

    /**
     * Stores [bytes] under [key] atomically with truthful [meta], then
     * prunes to the size limit. Sidecar lands first: an image without
     * metadata is a miss, never guessed at.
     */
    fun put(key: String, bytes: ByteArray, meta: EnhanceCacheMeta) {
        if (bytes.isEmpty()) return
        runCatching {
            dir.mkdirs()
            val metaText = meta.appliedModes.joinToString(",") { it.name } +
                "\n" + if (meta.alreadyColor) "1" else "0"
            writeAtomically(metaFor(key), metaText.toByteArray(Charsets.UTF_8))
            writeAtomically(fileFor(key), bytes)
            runCatching { fileFor(key).setLastModified(System.currentTimeMillis()) }
        }
        prune()
    }

    private fun writeAtomically(target: File, bytes: ByteArray) {
        val tmp = File(dir, ".tmp-${UUID.randomUUID()}")
        try {
            tmp.writeBytes(bytes)
            if (!tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }
        } finally {
            if (tmp.exists()) tmp.delete()
        }
    }

    fun sizeBytes(): Long {
        val files = dir.listFiles() ?: return 0L
        return files.sumOf { if (it.isFile) it.length() else 0L }
    }

    fun clear() {
        dir.listFiles()?.forEach { runCatching { it.delete() } }
    }

    /** Deletes least-recently-used entries until the cache fits the limit. */
    fun prune(limitBytes: Long = EnhanceLogic.CACHE_LIMIT_BYTES) {
        pruneTempFiles()
        val all = dir.listFiles()?.filter { it.isFile } ?: return
        val images = all.filter { it.name.endsWith(EXTENSION) }
            .sortedBy { it.lastModified() }
        val imageNames = images.mapTo(HashSet()) { it.name.removeSuffix(EXTENSION) }
        all.filter {
            it.name.endsWith(META_EXTENSION) &&
                it.name.removeSuffix(META_EXTENSION) !in imageNames
        }.forEach { runCatching { it.delete() } }
        var total = all.sumOf { if (it.exists()) it.length() else 0L }
        if (total <= limitBytes) return
        for (file in images) {
            if (total <= limitBytes) break
            val meta = File(dir, file.name.removeSuffix(EXTENSION) + META_EXTENSION)
            val length = file.length() + if (meta.isFile) meta.length() else 0L
            if (runCatching { file.delete() }.getOrDefault(false)) {
                runCatching { meta.delete() }
                total -= length
            }
        }
    }

    private fun pruneTempFiles() {
        val cutoff = System.currentTimeMillis() - TEMP_MAX_AGE_MS
        dir.listFiles()
            ?.filter { it.isFile && it.name.startsWith(".tmp-") && it.lastModified() < cutoff }
            ?.forEach { runCatching { it.delete() } }
    }

    private fun fileFor(key: String): File = File(dir, safeName(key) + EXTENSION)

    private fun metaFor(key: String): File = File(dir, safeName(key) + META_EXTENSION)

    private fun safeName(key: String): String {
        return if (key.isNotEmpty() && key.all { it.isLetterOrDigit() || it == '-' || it == '_' }) {
            key
        } else {
            MessageDigest.getInstance("SHA-256")
                .digest(key.toByteArray(Charsets.UTF_8))
                .joinToString("") { "%02x".format(it) }
        }
    }

    private companion object {
        const val DIR_NAME = "enhance-cache"
        const val EXTENSION = ".jpg"
        const val META_EXTENSION = ".meta"
        const val TEMP_MAX_AGE_MS = 60L * 60L * 1000L
    }
}

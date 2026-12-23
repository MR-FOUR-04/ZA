package eu.kanade.tachiyomi.data.updater

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.security.MessageDigest
import java.util.zip.GZIPInputStream

/**
 * Pure-Kotlin applier for Verse VDLT1 binary delta patches.
 *
 * Reconstructs the exact byte-for-byte signed target APK from the user's
 * currently installed APK (`context.applicationInfo.sourceDir`) plus a small
 * `.vpatch` file. Every boundary (magic, version codes, sizes, source SHA-256,
 * and target SHA-256) is verified before returning; any mismatch throws so the
 * caller cleanly falls back to downloading the full APK.
 */
object VerseDeltaPatcher {

    private val MAGIC = byteArrayOf(
        'V'.code.toByte(),
        'D'.code.toByte(),
        'L'.code.toByte(),
        'T'.code.toByte(),
        '1'.code.toByte(),
    )
    private const val HEADER_SIZE = 93
    private const val OP_END = 0x00
    private const val OP_COPY = 0x01
    private const val OP_LITERAL = 0x02
    private const val IO_BUFFER_SIZE = 128 * 1024

    data class PatchHeader(
        val fromVersionCode: Int,
        val toVersionCode: Int,
        val fromSize: Long,
        val toSize: Long,
        val fromSha256: ByteArray,
        val toSha256: ByteArray,
    )

    fun readHeader(patchFile: File): PatchHeader {
        if (!patchFile.isFile || patchFile.length() < HEADER_SIZE) {
            throw IllegalArgumentException("Patch file missing or truncated")
        }
        DataInputStream(BufferedInputStream(FileInputStream(patchFile))).use { dis ->
            val magic = ByteArray(5)
            dis.readFully(magic)
            if (!magic.contentEquals(MAGIC)) {
                throw IllegalArgumentException("Invalid VDLT1 magic header")
            }
            val fromVersionCode = dis.readInt()
            val toVersionCode = dis.readInt()
            val fromSize = dis.readLong()
            val toSize = dis.readLong()
            val fromSha256 = ByteArray(32)
            val toSha256 = ByteArray(32)
            dis.readFully(fromSha256)
            dis.readFully(toSha256)
            return PatchHeader(
                fromVersionCode = fromVersionCode,
                toVersionCode = toVersionCode,
                fromSize = fromSize,
                toSize = toSize,
                fromSha256 = fromSha256,
                toSha256 = toSha256,
            )
        }
    }

    /**
     * Applies [patchFile] on top of [oldApk] and writes the reconstructed APK to [outputApk].
     *
     * Verifies both input and output SHA-256 checksums. Calls [onProgress] with 0..100.
     */
    fun applyPatch(
        oldApk: File,
        patchFile: File,
        outputApk: File,
        expectedFromVersionCode: Int? = null,
        expectedToVersionCode: Int? = null,
        onProgress: (Int) -> Unit = {},
    ) {
        val header = readHeader(patchFile)
        if (expectedFromVersionCode != null && header.fromVersionCode != expectedFromVersionCode) {
            throw IllegalStateException("Patch base version mismatch")
        }
        if (expectedToVersionCode != null && header.toVersionCode != expectedToVersionCode) {
            throw IllegalStateException("Patch target version mismatch")
        }
        if (!oldApk.isFile || oldApk.length() != header.fromSize) {
            throw IllegalStateException("Installed APK size mismatch")
        }
        if (!sha256Bytes(oldApk).contentEquals(header.fromSha256)) {
            throw IllegalStateException("Installed APK checksum mismatch")
        }
        if (header.toSize <= 0L) {
            throw IllegalStateException("Invalid target APK size")
        }

        val outDigest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(IO_BUFFER_SIZE)
        var written = 0L
        var lastProgress = -1

        fun reportProgress() {
            val pct = ((written * 100L) / header.toSize).toInt().coerceIn(0, 100)
            if (pct != lastProgress) {
                lastProgress = pct
                onProgress(pct)
            }
        }

        outputApk.parentFile?.mkdirs()
        FileInputStream(patchFile).use { rawFis ->
            // Skip the uncompressed 93-byte VDLT1 header.
            var skipped = 0L
            while (skipped < HEADER_SIZE) {
                val n = rawFis.skip(HEADER_SIZE - skipped)
                if (n <= 0) throw IllegalStateException("Could not skip VDLT1 header")
                skipped += n
            }
            DataInputStream(GZIPInputStream(BufferedInputStream(rawFis, IO_BUFFER_SIZE), IO_BUFFER_SIZE)).use { gz ->
                RandomAccessFile(oldApk, "r").use { oldRaf ->
                    BufferedOutputStream(FileOutputStream(outputApk), IO_BUFFER_SIZE).use { bos ->
                        while (true) {
                            val op = gz.read()
                            if (op < 0) throw IllegalStateException("Unexpected EOF in patch stream")
                            when (op) {
                                OP_END -> break

                                OP_COPY -> {
                                    val offset = gz.readLong()
                                    val length = gz.readInt()
                                    if (offset < 0L || length < 0 || offset + length > header.fromSize) {
                                        throw IllegalStateException("Invalid COPY range in patch")
                                    }
                                    oldRaf.seek(offset)
                                    var rem = length
                                    while (rem > 0) {
                                        val toRead = minOf(rem, buffer.size)
                                        val read = oldRaf.read(buffer, 0, toRead)
                                        if (read <= 0) throw IllegalStateException("Short read from installed APK")
                                        bos.write(buffer, 0, read)
                                        outDigest.update(buffer, 0, read)
                                        written += read
                                        rem -= read
                                    }
                                    reportProgress()
                                }

                                OP_LITERAL -> {
                                    val length = gz.readInt()
                                    if (length < 0) throw IllegalStateException("Invalid LITERAL length in patch")
                                    var rem = length
                                    while (rem > 0) {
                                        val toRead = minOf(rem, buffer.size)
                                        val read = gz.read(buffer, 0, toRead)
                                        if (read <= 0) throw IllegalStateException("Short read from patch literal")
                                        bos.write(buffer, 0, read)
                                        outDigest.update(buffer, 0, read)
                                        written += read
                                        rem -= read
                                    }
                                    reportProgress()
                                }

                                else -> throw IllegalStateException("Unknown patch opcode: $op")
                            }
                        }
                        bos.flush()
                    }
                }
            }
        }

        if (written != header.toSize) {
            outputApk.delete()
            throw IllegalStateException("Reconstructed APK size mismatch: $written != ${header.toSize}")
        }
        if (!outDigest.digest().contentEquals(header.toSha256)) {
            outputApk.delete()
            throw IllegalStateException("Reconstructed APK SHA-256 mismatch")
        }
        onProgress(100)
    }

    private fun sha256Bytes(file: File): ByteArray {
        val digest = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(IO_BUFFER_SIZE)
        FileInputStream(file).use { fis ->
            while (true) {
                val n = fis.read(buf)
                if (n <= 0) break
                digest.update(buf, 0, n)
            }
        }
        return digest.digest()
    }
}

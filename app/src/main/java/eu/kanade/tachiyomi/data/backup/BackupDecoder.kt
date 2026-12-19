package eu.kanade.tachiyomi.data.backup

import android.content.Context
import android.net.Uri
import eu.kanade.tachiyomi.data.backup.models.Backup
import eu.kanade.tachiyomi.data.backup.models.LegacyBackup
import kotlinx.serialization.SerializationException
import kotlinx.serialization.protobuf.ProtoBuf
import okio.Buffer
import okio.BufferedSource
import okio.buffer
import okio.gzip
import okio.source
import tachiyomi.core.common.i18n.stringResource
import tachiyomi.i18n.MR
import tachiyomi.i18n.invalid_backup_file_json
import tachiyomi.i18n.invalid_backup_file_unknown
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.io.IOException

class BackupDecoder(
    private val context: Context,
    private val parser: ProtoBuf = Injekt.get(),
) {
    /**
     * Decode a potentially-gzipped backup.
     *
     * [maxDecompressedBytes] bounds the decompressed
     * size: validation passes a bound so a gzip bomb is
     * rejected as an invalid file instead of expanding
     * into an out-of-memory crash; the restore worker
     * passes none, keeping its failure an honest work
     * FAILED.
     */
    fun decode(uri: Uri, maxDecompressedBytes: Long = Long.MAX_VALUE): Backup {
        return context.contentResolver.openInputStream(uri)!!.use { inputStream ->
            val source = inputStream.source().buffer()

            val peeked = source.peek().apply {
                require(2)
            }
            val id1id2 = peeked.readShort()
            val backupString = when (id1id2.toInt()) {
                0x1f8b -> source.gzip().buffer()

                // 0x1f8b is gzip magic bytes
                MAGIC_JSON_SIGNATURE1, MAGIC_JSON_SIGNATURE2, MAGIC_JSON_SIGNATURE3 -> {
                    throw IOException(context.stringResource(MR.strings.invalid_backup_file_json))
                }

                else -> source
            }.use { it.readBounded(maxDecompressedBytes) }

            try {
                if (BackupDetector.isLegacyBackup(backupString)) {
                    parser.decodeFromByteArray(LegacyBackup.serializer(), backupString)
                        .toBackup()
                } else {
                    parser.decodeFromByteArray(Backup.serializer(), backupString)
                }
            } catch (_: SerializationException) {
                throw IOException(context.stringResource(MR.strings.invalid_backup_file_unknown))
            }
        }
    }

    /**
     * Reads the whole (decompressed) stream, refusing
     * more than [maxBytes]. The read stops one chunk
     * past the bound instead of materializing the full
     * expansion first, so a gzip bomb's peak memory
     * stays near the bound, not the bomb's size. With
     * no bound ([Long.MAX_VALUE]) this is the plain
     * read-all it replaces.
     */
    private fun BufferedSource.readBounded(maxBytes: Long): ByteArray {
        val out = Buffer()
        var total = 0L
        while (true) {
            val read = read(out, READ_CHUNK_BYTES)
            if (read == -1L) break
            total += read
            if (total > maxBytes) {
                throw IOException(
                    context.stringResource(MR.strings.invalid_backup_file_unknown),
                )
            }
        }
        return out.readByteArray()
    }

    companion object {
        private const val MAGIC_JSON_SIGNATURE1 = 0x7b7d // `{}`
        private const val MAGIC_JSON_SIGNATURE2 = 0x7b22 // `{"`
        private const val MAGIC_JSON_SIGNATURE3 = 0x7b0a // `{\n`
        private const val READ_CHUNK_BYTES = 64L * 1024
    }
}

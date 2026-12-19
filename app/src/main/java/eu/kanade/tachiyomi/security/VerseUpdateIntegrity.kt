package eu.kanade.tachiyomi.security

import java.io.File
import java.security.MessageDigest
import java.util.Locale

/**
 * Integrity check for a downloaded update APK against the SHA-256 the
 * Verse backend publishes in `GET /config` (`apkSha256`).
 *
 * The backend value is the anchor: it travels over the authenticated TLS
 * connection to the Verse backend, while the APK itself is fetched from a
 * file host. A download whose bytes do not hash to the published value is
 * not the update Verse published, so it is deleted and never installed.
 *
 * When the backend has not published a hash yet (empty or malformed
 * `apkSha256`), verification is [Verification.UNVERIFIABLE] and the update
 * proceeds as before: a missing server value must not brick updates for
 * everyone. A downloaded file that cannot even be read hashes to nothing,
 * which is treated as a mismatch rather than waved through.
 *
 * The published hash belongs to one specific build, so it is only ever
 * compared against a download of that same version ([hashBinding]): a
 * version skew between the stored config and the downloaded file triggers
 * one config refetch, and a file whose version still cannot be bound to a
 * published hash is [Verification.UNVERIFIABLE] rather than a false
 * mismatch. The archive signer check ([AppSignatureGuard.archiveSignerCheck])
 * still applies in that case, so an unverifiable hash never waves through
 * an APK signed by someone else.
 */
object VerseUpdateIntegrity {

    enum class Verification {
        /** The file hashes to the published SHA-256. */
        MATCH,

        /** A published SHA-256 exists and the file does not hash to it. */
        MISMATCH,

        /** No usable published SHA-256; the file cannot be checked. */
        UNVERIFIABLE,
    }

    /** How a downloaded file's version binds to the published hash. */
    enum class HashBinding {
        /** A hash is known for exactly this version; compare against it. */
        VERIFY_AGAINST_HASH,

        /** Versions disagree; refetch `/config` once before deciding. */
        REFETCH_CONFIG,

        /** No hash can be bound to this version; do not delete on hash. */
        UNVERIFIABLE,
    }

    private const val SHA256_HEX_LENGTH = 64

    /** Verifies [file] against the backend-published [expectedSha256]. */
    fun verifyApk(file: File, expectedSha256: String): Verification {
        val expected = normalizeSha256(expectedSha256)
        if (expected.length != SHA256_HEX_LENGTH) return Verification.UNVERIFIABLE
        val actual = sha256Hex(file) ?: return Verification.MISMATCH
        return if (actual == expected) Verification.MATCH else Verification.MISMATCH
    }

    /** True when [raw] carries a usable SHA-256 (64 hex characters). */
    fun isVerifiable(raw: String): Boolean = normalizeSha256(raw).length == SHA256_HEX_LENGTH

    /**
     * Decides whether the published hash may be compared against a download
     * of [downloadedVersionCode]. [configLatestVersionCode] is the stored
     * config's latest version (null when no config is stored; 0 when the
     * backend published a hash without a version, in which case the hash is
     * verified directly). [persistedHashVersionCode] is the version of the
     * last verifiable hash the backend ever published, when one is stored:
     * a download of exactly that version can always be verified against it.
     * Anything else — a version skew, or no stored config at all — asks for
     * one refetch ([alreadyRefetched] false) so the decision binds to the
     * config the backend serves now; when the file still cannot be bound
     * to a published hash after that refetch, it must not be deleted as a
     * mismatch. A refetch that fails outright is the caller's cue to treat
     * the file as unverifiable.
     */
    fun hashBinding(
        downloadedVersionCode: Long,
        configLatestVersionCode: Int?,
        persistedHashVersionCode: Long?,
        alreadyRefetched: Boolean,
    ): HashBinding {
        val boundToConfig = configLatestVersionCode != null &&
            (configLatestVersionCode == 0 || configLatestVersionCode.toLong() == downloadedVersionCode)
        val boundToPersisted = persistedHashVersionCode != null &&
            persistedHashVersionCode == downloadedVersionCode
        return when {
            boundToConfig || boundToPersisted -> HashBinding.VERIFY_AGAINST_HASH
            !alreadyRefetched -> HashBinding.REFETCH_CONFIG
            else -> HashBinding.UNVERIFIABLE
        }
    }

    /**
     * Combines the hash result with the archive signer check. A signer
     * mismatch is decisive on its own: the file was not signed by the Verse
     * release key, so it is a mismatch whatever the hash says. An unreadable
     * signer (or a build variant the guard does not apply to) falls back to
     * the hash result, and Android's own signer check remains the last line
     * at install time.
     */
    fun combineVerification(
        hash: Verification,
        signer: AppSignatureGuard.SignerCheck,
    ): Verification {
        return when (signer) {
            AppSignatureGuard.SignerCheck.MISMATCH -> Verification.MISMATCH

            AppSignatureGuard.SignerCheck.MATCH,
            AppSignatureGuard.SignerCheck.UNREADABLE,
            -> hash
        }
    }

    /**
     * Canonical form of a SHA-256 string: uppercase hex with separators
     * (colons, spaces) removed, so values copied from certificate tools
     * compare equal to plain hex.
     */
    fun normalizeSha256(raw: String): String {
        return raw.uppercase(Locale.ROOT).filter { it in '0'..'9' || it in 'A'..'F' }
    }

    /** Short display form, e.g. `483A0531…C9F3E2A1`; full value stays copyable. */
    fun shortenedSha256(raw: String): String {
        val normalized = normalizeSha256(raw)
        return if (normalized.length == SHA256_HEX_LENGTH) {
            "${normalized.take(8)}…${normalized.takeLast(8)}"
        } else {
            normalized
        }
    }

    /** Streaming SHA-256 of [file] as uppercase hex, or null when unreadable. */
    fun sha256Hex(file: File): String? {
        return try {
            val digest = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { input ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    digest.update(buffer, 0, read)
                }
            }
            digest.digest().toUpperHex()
        } catch (_: Exception) {
            null
        }
    }
}

private val HEX_DIGITS = "0123456789ABCDEF".toCharArray()

/**
 * Uppercase hex encoding built from a fixed digit table. Locale-sensitive
 * formatters (`"%02X".format(...)`) localize digits under locales such as
 * ar-EG and fa-IR, which would corrupt every digest comparison for users
 * on those locales; this encoding cannot.
 */
internal fun ByteArray.toUpperHex(): String {
    val chars = CharArray(size * 2)
    forEachIndexed { index, byte ->
        val value = byte.toInt() and 0xFF
        chars[index * 2] = HEX_DIGITS[value ushr 4]
        chars[index * 2 + 1] = HEX_DIGITS[value and 0x0F]
    }
    return String(chars)
}

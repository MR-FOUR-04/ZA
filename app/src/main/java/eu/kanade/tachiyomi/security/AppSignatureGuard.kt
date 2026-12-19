package eu.kanade.tachiyomi.security

import android.content.Context
import android.content.pm.PackageManager
import android.content.pm.SigningInfo
import android.os.Build
import eu.kanade.tachiyomi.BuildConfig
import java.io.File
import java.security.MessageDigest

/**
 * Runtime self-check of this build's signing certificate.
 *
 * The published Verse build is signed with one fixed release certificate.
 * If the installed copy was re-signed by someone else (a modified or
 * repackaged APK), its signer digest will not match [EXPECTED_CERT_SHA256]
 * and the app warns the user and refuses to run the in-app update path:
 * installing an official update over a re-signed copy would fail Android's
 * own signature check anyway, and quietly updating a tampered copy would
 * hide the tampering.
 *
 * The check is fail-safe by construction: any error while reading the
 * signing info yields [Status.INCONCLUSIVE], which never blocks anything
 * and never crashes. Development variants (debug, preview, benchmark) are
 * signed with the debug key and carry suffixed application ids, so only
 * the published release build is held to the release certificate; every
 * other variant reports [Status.INCONCLUSIVE].
 *
 * A conclusive result ([Status.MATCH] or [Status.MISMATCH]) is cached for
 * the process; [Status.INCONCLUSIVE] is recomputed on the next call so a
 * transient read failure cannot mute the guard for the whole session.
 * [eu.kanade.tachiyomi.App] warms the cache on a background thread at
 * startup, so callers on the main thread normally read a ready value.
 */
object AppSignatureGuard {

    enum class Status {
        /** The expected release certificate is among the current signers. */
        MATCH,

        /** Signing info was read and the expected certificate is not a signer. */
        MISMATCH,

        /** The check could not conclude; nothing is blocked. */
        INCONCLUSIVE,
    }

    /** Outcome of checking a downloaded APK archive's signer. */
    enum class SignerCheck {
        /** The expected release certificate signed the archive. */
        MATCH,

        /** The archive's signer was read and is not the release certificate. */
        MISMATCH,

        /** The archive signer could not be read, or the guard does not apply. */
        UNREADABLE,
    }

    /** SHA-256 fingerprint of the Verse release signing certificate. */
    private const val EXPECTED_CERT_SHA256 =
        "74F6884AD6F9CD3593EEA79385406FA452AB5E3C78B30A60A37BB992DA11D47C"

    /** Application id of the published build; dev variants carry suffixes. */
    private const val RELEASE_APPLICATION_ID = "com.asgardverse"

    private val statusCache = SignatureStatusCache()

    /** The signing-certificate status of the running build. */
    fun status(context: Context): Status {
        return statusCache.get { computeStatus(context) }
    }

    /** True only when the copy is positively known to be re-signed. */
    fun isTampered(context: Context): Boolean = status(context) == Status.MISMATCH

    /**
     * Checks the signer of a downloaded update [file] against the release
     * certificate, as defense in depth behind the published SHA-256: a
     * swapped or re-signed download is refused even when no hash is
     * published. [SignerCheck.UNREADABLE] (unreadable archive, or a build
     * variant this guard does not apply to) leaves the decision to the hash
     * check; see [VerseUpdateIntegrity.combineVerification].
     */
    fun archiveSignerCheck(context: Context, file: File): SignerCheck {
        if (!isGuardApplicable()) return SignerCheck.UNREADABLE
        val digests = archiveSignerDigests(context, file) ?: return SignerCheck.UNREADABLE
        if (digests.isEmpty()) return SignerCheck.UNREADABLE
        return if (EXPECTED_CERT_SHA256 in digests) SignerCheck.MATCH else SignerCheck.MISMATCH
    }

    private fun isGuardApplicable(): Boolean {
        return !BuildConfig.DEBUG && BuildConfig.APPLICATION_ID == RELEASE_APPLICATION_ID
    }

    private fun computeStatus(context: Context): Status {
        if (!isGuardApplicable()) {
            return Status.INCONCLUSIVE
        }
        return try {
            val digests = currentSignerDigests(context)
            when {
                digests.isEmpty() -> Status.INCONCLUSIVE
                EXPECTED_CERT_SHA256 in digests -> Status.MATCH
                else -> Status.MISMATCH
            }
        } catch (_: Exception) {
            Status.INCONCLUSIVE
        }
    }

    /**
     * SHA-256 digests (uppercase hex) of the certificates that signed the
     * installed APK. Multiple signers are all returned; the check passes
     * when the expected certificate is any one of them.
     */
    @Suppress("DEPRECATION")
    private fun currentSignerDigests(context: Context): Set<String> {
        val packageManager = context.packageManager
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val info = packageManager.getPackageInfo(
                context.packageName,
                PackageManager.GET_SIGNING_CERTIFICATES,
            )
            signingInfoDigests(info.signingInfo)
        } else {
            // API 26-27 predate GET_SIGNING_CERTIFICATES.
            val info = packageManager.getPackageInfo(
                context.packageName,
                PackageManager.GET_SIGNATURES,
            )
            info.signatures?.map { sha256Hex(it.toByteArray()) }?.toSet().orEmpty()
        }
    }

    /**
     * SHA-256 digests of the certificates that signed the APK archive at
     * [file], or null when the archive's signing info cannot be read.
     */
    @Suppress("DEPRECATION")
    private fun archiveSignerDigests(context: Context, file: File): Set<String>? {
        return try {
            val packageManager = context.packageManager
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val info = packageManager.getPackageArchiveInfo(
                    file.absolutePath,
                    PackageManager.GET_SIGNING_CERTIFICATES,
                ) ?: return null
                val signingInfo = info.signingInfo ?: return null
                signingInfoDigests(signingInfo)
            } else {
                val info = packageManager.getPackageArchiveInfo(
                    file.absolutePath,
                    PackageManager.GET_SIGNATURES,
                ) ?: return null
                info.signatures?.map { sha256Hex(it.toByteArray()) }?.toSet()
            }
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Digests of the current signers in [signingInfo], plus — for a single
     * signer — the signing-certificate history, so a build signed after a
     * legitimate key rotation still matches the certificate it rotated
     * from. With multiple signers the history is not a lineage and is
     * ignored.
     */
    private fun signingInfoDigests(signingInfo: SigningInfo?): Set<String> {
        if (signingInfo == null) return emptySet()
        val signatures = signingInfo.apkContentsSigners?.toList().orEmpty().toMutableList()
        if (!signingInfo.hasMultipleSigners()) {
            signatures += signingInfo.signingCertificateHistory?.toList().orEmpty()
        }
        return signatures.map { sha256Hex(it.toByteArray()) }.toSet()
    }

    private fun sha256Hex(bytes: ByteArray): String {
        return MessageDigest.getInstance("SHA-256").digest(bytes).toUpperHex()
    }
}

/**
 * Process cache for [AppSignatureGuard.status]. Only conclusive results
 * ([AppSignatureGuard.Status.MATCH] and [AppSignatureGuard.Status.MISMATCH])
 * are cached; [AppSignatureGuard.Status.INCONCLUSIVE] is recomputed on the
 * next call so a transient failure to read the signing info cannot disable
 * the guard for the rest of the process.
 */
internal class SignatureStatusCache {

    @Volatile
    private var cachedStatus: AppSignatureGuard.Status? = null

    fun get(compute: () -> AppSignatureGuard.Status): AppSignatureGuard.Status {
        cachedStatus?.let { return it }
        val result = compute()
        if (result != AppSignatureGuard.Status.INCONCLUSIVE) {
            cachedStatus = result
        }
        return result
    }
}

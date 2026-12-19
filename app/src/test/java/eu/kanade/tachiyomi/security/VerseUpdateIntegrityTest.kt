package eu.kanade.tachiyomi.security

import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldMatch
import org.junit.jupiter.api.Test
import java.io.File
import java.util.Locale

class VerseUpdateIntegrityTest {

    /** SHA-256 of "abc", the standard test vector. */
    private val abcSha256 = "BA7816BF8F01CFEA414140DE5DAE2223B00361A396177A9CB410FF61F20015AD"

    private fun tempFile(content: String): File {
        return File.createTempFile("verse-update-test", ".apk").apply {
            writeBytes(content.toByteArray(Charsets.UTF_8))
            deleteOnExit()
        }
    }

    private fun <T> withDefaultLocale(tag: String, block: () -> T): T {
        val previous = Locale.getDefault()
        Locale.setDefault(Locale.forLanguageTag(tag))
        try {
            return block()
        } finally {
            Locale.setDefault(previous)
        }
    }

    @Test
    fun `hex encoding stays ASCII under digit-localizing locales`() {
        // ar-EG and fa-IR localize formatter digits; digest hex must not.
        for (tag in listOf("ar-EG", "fa-IR")) {
            withDefaultLocale(tag) {
                byteArrayOf(0xAB.toByte(), 0x1F, 0x00, 0xFF.toByte()).toUpperHex() shouldBe "AB1F00FF"
                VerseUpdateIntegrity.sha256Hex(tempFile("abc")) shouldBe abcSha256
                VerseUpdateIntegrity.sha256Hex(tempFile("abc"))!! shouldMatch Regex("^[0-9A-F]{64}$")
            }
        }
    }

    @Test
    fun `normalize strips separators and uppercases`() {
        VerseUpdateIntegrity.normalizeSha256("ba78:16bf 8f01") shouldBe "BA7816BF8F01"
        VerseUpdateIntegrity.isVerifiable(abcSha256.lowercase(Locale.ROOT)) shouldBe true
        VerseUpdateIntegrity.isVerifiable("") shouldBe false
        VerseUpdateIntegrity.isVerifiable("not-a-hash") shouldBe false
    }

    @Test
    fun `verify matches mismatches and unverifiable`() {
        val file = tempFile("abc")
        VerseUpdateIntegrity.verifyApk(file, abcSha256) shouldBe
            VerseUpdateIntegrity.Verification.MATCH
        VerseUpdateIntegrity.verifyApk(file, abcSha256.lowercase(Locale.ROOT)) shouldBe
            VerseUpdateIntegrity.Verification.MATCH
        VerseUpdateIntegrity.verifyApk(file, "0".repeat(64)) shouldBe
            VerseUpdateIntegrity.Verification.MISMATCH
        VerseUpdateIntegrity.verifyApk(file, "") shouldBe
            VerseUpdateIntegrity.Verification.UNVERIFIABLE
        VerseUpdateIntegrity.verifyApk(file, "malformed") shouldBe
            VerseUpdateIntegrity.Verification.UNVERIFIABLE
        VerseUpdateIntegrity.verifyApk(File(file.absolutePath + ".missing"), abcSha256) shouldBe
            VerseUpdateIntegrity.Verification.MISMATCH
    }

    @Test
    fun `hash binds to the config version`() {
        VerseUpdateIntegrity.hashBinding(
            downloadedVersionCode = 1143,
            configLatestVersionCode = 1143,
            persistedHashVersionCode = null,
            alreadyRefetched = false,
        ) shouldBe VerseUpdateIntegrity.HashBinding.VERIFY_AGAINST_HASH
    }

    @Test
    fun `hash published without a version verifies directly`() {
        VerseUpdateIntegrity.hashBinding(
            downloadedVersionCode = 1143,
            configLatestVersionCode = 0,
            persistedHashVersionCode = null,
            alreadyRefetched = false,
        ) shouldBe VerseUpdateIntegrity.HashBinding.VERIFY_AGAINST_HASH
    }

    @Test
    fun `persisted hash binds its exact version even when config moved on`() {
        VerseUpdateIntegrity.hashBinding(
            downloadedVersionCode = 1142,
            configLatestVersionCode = 1143,
            persistedHashVersionCode = 1142,
            alreadyRefetched = false,
        ) shouldBe VerseUpdateIntegrity.HashBinding.VERIFY_AGAINST_HASH
    }

    @Test
    fun `version skew refetches once then gives up unverifiable`() {
        VerseUpdateIntegrity.hashBinding(
            downloadedVersionCode = 1143,
            configLatestVersionCode = 1142,
            persistedHashVersionCode = null,
            alreadyRefetched = false,
        ) shouldBe VerseUpdateIntegrity.HashBinding.REFETCH_CONFIG
        VerseUpdateIntegrity.hashBinding(
            downloadedVersionCode = 1143,
            configLatestVersionCode = 1142,
            persistedHashVersionCode = null,
            alreadyRefetched = true,
        ) shouldBe VerseUpdateIntegrity.HashBinding.UNVERIFIABLE
    }

    @Test
    fun `no config refetches once then gives up unverifiable`() {
        VerseUpdateIntegrity.hashBinding(
            downloadedVersionCode = 1143,
            configLatestVersionCode = null,
            persistedHashVersionCode = null,
            alreadyRefetched = false,
        ) shouldBe VerseUpdateIntegrity.HashBinding.REFETCH_CONFIG
        VerseUpdateIntegrity.hashBinding(
            downloadedVersionCode = 1143,
            configLatestVersionCode = null,
            persistedHashVersionCode = null,
            alreadyRefetched = true,
        ) shouldBe VerseUpdateIntegrity.HashBinding.UNVERIFIABLE
        VerseUpdateIntegrity.hashBinding(
            downloadedVersionCode = 1143,
            configLatestVersionCode = null,
            persistedHashVersionCode = 1143,
            alreadyRefetched = false,
        ) shouldBe VerseUpdateIntegrity.HashBinding.VERIFY_AGAINST_HASH
    }

    @Test
    fun `signer mismatch overrides any hash result`() {
        VerseUpdateIntegrity.combineVerification(
            VerseUpdateIntegrity.Verification.MATCH,
            AppSignatureGuard.SignerCheck.MISMATCH,
        ) shouldBe VerseUpdateIntegrity.Verification.MISMATCH
        VerseUpdateIntegrity.combineVerification(
            VerseUpdateIntegrity.Verification.UNVERIFIABLE,
            AppSignatureGuard.SignerCheck.MISMATCH,
        ) shouldBe VerseUpdateIntegrity.Verification.MISMATCH
    }

    @Test
    fun `unreadable signer falls back to the hash result`() {
        VerseUpdateIntegrity.combineVerification(
            VerseUpdateIntegrity.Verification.MATCH,
            AppSignatureGuard.SignerCheck.UNREADABLE,
        ) shouldBe VerseUpdateIntegrity.Verification.MATCH
        VerseUpdateIntegrity.combineVerification(
            VerseUpdateIntegrity.Verification.MISMATCH,
            AppSignatureGuard.SignerCheck.UNREADABLE,
        ) shouldBe VerseUpdateIntegrity.Verification.MISMATCH
        VerseUpdateIntegrity.combineVerification(
            VerseUpdateIntegrity.Verification.UNVERIFIABLE,
            AppSignatureGuard.SignerCheck.MATCH,
        ) shouldBe VerseUpdateIntegrity.Verification.UNVERIFIABLE
    }
}

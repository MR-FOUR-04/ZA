package mihon.domain.extension.manga.model

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import tachiyomi.domain.source.model.legacyLangOf

class MangaContentWarningTest {

    @Test
    fun `store index mapping follows the protobuf enum`() {
        MangaContentWarning.fromStoreIndex(0) shouldBe MangaContentWarning.SAFE
        MangaContentWarning.fromStoreIndex(1) shouldBe MangaContentWarning.SAFE
        MangaContentWarning.fromStoreIndex(2) shouldBe MangaContentWarning.MIXED
        MangaContentWarning.fromStoreIndex(3) shouldBe MangaContentWarning.NSFW
        MangaContentWarning.fromStoreIndex(99) shouldBe MangaContentWarning.SAFE
    }

    @Test
    fun `apk metadata mapping differs from the store index mapping`() {
        MangaContentWarning.fromApkMetadata(0) shouldBe MangaContentWarning.SAFE
        MangaContentWarning.fromApkMetadata(1) shouldBe MangaContentWarning.MIXED
        MangaContentWarning.fromApkMetadata(2) shouldBe MangaContentWarning.NSFW
        MangaContentWarning.fromApkMetadata(3) shouldBe MangaContentWarning.SAFE
    }

    @Test
    fun `anime apk metadata distinguishes MIXED and fails closed`() {
        MangaContentWarning.fromAnimeApkMetadata(0) shouldBe MangaContentWarning.SAFE
        MangaContentWarning.fromAnimeApkMetadata(1) shouldBe MangaContentWarning.MIXED
        MangaContentWarning.fromAnimeApkMetadata(2) shouldBe MangaContentWarning.NSFW
        MangaContentWarning.fromAnimeApkMetadata(3) shouldBe MangaContentWarning.NSFW
        MangaContentWarning.fromAnimeApkMetadata(-1) shouldBe MangaContentWarning.NSFW
    }

    @Test
    fun `legacy nsfw flag maps to NSFW only when set`() {
        MangaContentWarning.fromLegacyNsfw(1) shouldBe MangaContentWarning.NSFW
        MangaContentWarning.fromLegacyNsfw(0) shouldBe MangaContentWarning.SAFE
    }

    @Test
    fun `legacyLangOf maps BCP-47 multi and undetermined back to legacy values`() {
        legacyLangOf("mul") shouldBe "all"
        legacyLangOf("und") shouldBe "other"
        legacyLangOf("ar") shouldBe "ar"
        legacyLangOf("pt-BR") shouldBe "pt-BR"
    }
}

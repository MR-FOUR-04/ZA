package mihon.data.extension.manga

import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import kotlinx.serialization.decodeFromByteArray
import kotlinx.serialization.encodeToByteArray
import kotlinx.serialization.json.Json
import kotlinx.serialization.protobuf.ProtoBuf
import mihon.data.extension.manga.model.NetworkLegacyMangaExtension
import mihon.data.extension.manga.model.NetworkLegacyMangaExtensionRepo
import mihon.data.extension.manga.model.NetworkMangaExtensionStore
import mihon.data.extension.manga.model.toAvailableExtensions
import mihon.domain.extension.manga.model.MangaContentWarning
import org.junit.jupiter.api.Test

class NetworkMangaExtensionStoreTest {

    private val json = Json { ignoreUnknownKeys = true }
    private val protoBuf = ProtoBuf

    private fun sampleStore() = NetworkMangaExtensionStore(
        name = "Test Store",
        badgeLabel = "Test",
        signingKey = "abc123",
        contact = NetworkMangaExtensionStore.Contact(website = "https://example.com", discord = null),
        iconUrl = "https://example.com/icon.png",
        extensionList = NetworkMangaExtensionStore.ExtensionList(
            extensions = listOf(
                NetworkMangaExtensionStore.Extension(
                    name = "Arabic Source",
                    packageName = "eu.kanade.tachiyomi.extension.ar.test",
                    resources = NetworkMangaExtensionStore.Resources(
                        apkUrl = "https://example.com/apk/test.apk",
                        iconUrl = "https://example.com/icon/test.png",
                    ),
                    extensionLib = "1.6",
                    versionCode = 42,
                    versionName = "1.6.42",
                    contentWarning = NetworkMangaExtensionStore.ContentWarning.MIXED,
                    sources = listOf(
                        NetworkMangaExtensionStore.Source(
                            id = 7,
                            name = "Arabic Source",
                            language = "ar",
                            homeUrl = "https://example.com",
                        ),
                        NetworkMangaExtensionStore.Source(
                            id = 8,
                            name = "Multi Source",
                            language = "mul",
                            homeUrl = "https://example.com/multi",
                        ),
                    ),
                ),
            ),
        ),
        extensionListUrl = null,
    )

    @Test
    fun `protobuf round trip preserves store and extension fields`() {
        val encoded = protoBuf.encodeToByteArray(NetworkMangaExtensionStore.serializer(), sampleStore())
        val decoded = protoBuf.decodeFromByteArray<NetworkMangaExtensionStore>(encoded)

        decoded.name shouldBe "Test Store"
        decoded.signingKey shouldBe "abc123"
        decoded.iconUrl shouldBe "https://example.com/icon.png"
        val extension = decoded.extensionList!!.extensions.single()
        extension.packageName shouldBe "eu.kanade.tachiyomi.extension.ar.test"
        extension.contentWarning shouldBe NetworkMangaExtensionStore.ContentWarning.MIXED
        extension.sources shouldHaveSize 2
    }

    @Test
    fun `available mapping applies tier, language and absolute urls`() {
        val store = sampleStore().toExtensionStore("https://example.com/index.pb")
        val available = sampleStore().extensionList!!.toAvailableExtensions(store).single()

        available.apkUrl shouldBe "https://example.com/apk/test.apk"
        available.libVersion shouldBe 1.6
        available.contentWarning shouldBe MangaContentWarning.MIXED
        available.isNsfw shouldBe true
        available.lang shouldBe "all"
        available.sources[0].lang shouldBe "ar"
        available.sources[1].lang shouldBe "all"
        available.store shouldBe store
    }

    @Test
    fun `json store index decodes with the same schema`() {
        val decoded = json.decodeFromString<NetworkMangaExtensionStore>(
            """
            {
              "name": "JSON Store",
              "badgeLabel": "JSON",
              "signingKey": "def456",
              "contact": {"website": "https://example.com", "discord": null},
              "iconUrl": null,
              "extensionList": {"extensions": []},
              "extensionListUrl": null
            }
            """.trimIndent(),
        )

        decoded.name shouldBe "JSON Store"
        decoded.extensionList!!.extensions shouldHaveSize 0
    }

    @Test
    fun `legacy repo json exposes index_v2 for auto upgrade`() {
        val decoded = json.decodeFromString<NetworkLegacyMangaExtensionRepo>(
            """
            {
              "index_v2": "https://example.com/index.pb",
              "meta": {
                "name": "Legacy Repo",
                "shortName": "Legacy",
                "website": "https://example.com",
                "signingKeyFingerprint": "aaa111"
              }
            }
            """.trimIndent(),
        )

        decoded.indexV2 shouldBe "https://example.com/index.pb"
        val store = decoded.toExtensionStore("https://example.com/repo.json")
        store.isLegacy shouldBe true
        store.signingKey shouldBe "aaa111"
        store.badgeLabel shouldBe "Legacy"
    }

    @Test
    fun `legacy extension maps nsfw flag and builds apk url from store base`() {
        val legacy = json.decodeFromString<List<NetworkLegacyMangaExtension>>(
            """
            [
              {
                "name": "Tachiyomi: Old Source",
                "pkg": "eu.kanade.tachiyomi.extension.en.old",
                "apk": "old-v1.5.3.apk",
                "lang": "en",
                "code": 3,
                "version": "1.5.3",
                "nsfw": 1,
                "sources": [
                  {"id": 1, "lang": "en", "name": "Old Source", "baseUrl": "https://example.com"}
                ]
              }
            ]
            """.trimIndent(),
        ).single()

        val store = sampleStore().toExtensionStore("https://example.com/repo.json")
        val available = legacy.toAvailableExtension(store, "https://example.com")

        available.name shouldBe "Old Source"
        available.apkUrl shouldBe "https://example.com/apk/old-v1.5.3.apk"
        available.libVersion shouldBe 1.5
        available.contentWarning shouldBe MangaContentWarning.NSFW
    }
}

package mihon.domain.communitystore

import io.kotest.matchers.shouldBe
import mihon.domain.communitystore.model.CommunityStore
import mihon.domain.extension.anime.model.AnimeExtensionStore
import mihon.domain.extension.manga.model.MangaExtensionStore
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.parallel.Execution
import org.junit.jupiter.api.parallel.ExecutionMode

@Execution(ExecutionMode.CONCURRENT)
class CommunityStoreMatcherTest {

    private val yuzono = CommunityStoreCatalog.entries.first { it.id == "yuzono-anime" }
    private val secozzi = CommunityStoreCatalog.secozzi
    private val keiyoushi = CommunityStoreCatalog.entries.first { it.id == "keiyoushi" }
    private val bilalmesk = CommunityStoreCatalog.entries.first { it.id == "bilalmesk" }

    @Test
    fun `catalog has curated stores per side with unique ids`() {
        CommunityStoreCatalog.bySide(CommunityStore.Side.ANIME).size shouldBe 7
        CommunityStoreCatalog.bySide(CommunityStore.Side.MANGA).size shouldBe 6
        CommunityStoreCatalog.entries.map { it.id }.distinct().size shouldBe 13
    }

    @Test
    fun `catalog fingerprints are hex64 or null and urls are https`() {
        CommunityStoreCatalog.entries.forEach { entry ->
            entry.storeUrl.startsWith("https://") shouldBe true
            entry.signingKeyFingerprint?.let { fingerprint ->
                fingerprint.matches(Regex("[0-9a-f]{64}")) shouldBe true
            }
        }
    }

    @Test
    fun `anime store matches by fingerprint after v2 upgrade`() {
        val store = animeStore(
            indexUrl = "https://github.com/yuzono/anime-repo/raw/repo/index.pb",
            signingKey = yuzono.signingKeyFingerprint!!,
        )
        CommunityStoreMatcher.isEnabled(yuzono, listOf(store), emptyList()) shouldBe true
    }

    @Test
    fun `anime store matches by canonical url across legacy and repo json forms`() {
        val store = animeStore(
            indexUrl = "https://raw.githubusercontent.com/yuzono/anime-repo/repo/repo.json",
            signingKey = "NO_SIGNING_KEY",
        )
        CommunityStoreMatcher.isEnabled(yuzono, listOf(store), emptyList()) shouldBe true
    }

    @Test
    fun `secozzi matches its github raw v2 url`() {
        val store = animeStore(
            indexUrl = "https://github.com/Secozzi/aniyomi-extensions/raw/repo/index.pb",
            signingKey = "NO_SIGNING_KEY",
        )
        CommunityStoreMatcher.isEnabled(secozzi, listOf(store), emptyList()) shouldBe true
    }

    @Test
    fun `unrelated anime store does not enable an entry`() {
        val store = animeStore(
            indexUrl = "https://example.com/somewhere/index.min.json",
            signingKey = "NO_SIGNING_KEY",
        )
        CommunityStoreMatcher.isEnabled(yuzono, listOf(store), emptyList()) shouldBe false
    }

    @Test
    fun `manga repo matches by base url`() {
        val repo = mangaRepo(
            baseUrl = "https://raw.githubusercontent.com/Bilalmesk/mihon-extensions/repo",
            fingerprint = "0000000000000000000000000000000000000000000000000000000000000000",
        )
        CommunityStoreMatcher.isEnabled(bilalmesk, emptyList(), listOf(repo)) shouldBe true
    }

    @Test
    fun `manga repo matches by fingerprint even from a mirror url`() {
        val repo = mangaRepo(
            baseUrl = "https://mirror.example.com/bilalmesk",
            fingerprint = bilalmesk.signingKeyFingerprint!!.uppercase(),
        )
        CommunityStoreMatcher.isEnabled(bilalmesk, emptyList(), listOf(repo)) shouldBe true
    }

    @Test
    fun `entry without verified fingerprint never matches by fingerprint`() {
        val repo = mangaRepo(
            baseUrl = "https://example.com/other",
            fingerprint = "",
        )
        CommunityStoreMatcher.isEnabled(keiyoushi, emptyList(), listOf(repo)) shouldBe false
    }

    @Test
    fun `enable all plan skips enabled entries and dedupes`() {
        val entries = CommunityStoreCatalog.bySide(CommunityStore.Side.ANIME) + secozzi
        val plan = CommunityStoreMatcher.planEnableAll(entries, setOf(secozzi.id, yuzono.id))
        plan.map { it.id } shouldBe listOf(
            "verse-anime",
            "kholbi-anime",
            "salmanbappi-anime",
            "project-nox-anime",
            "amrkmn-x-anime",
        )
    }

    @Test
    fun `enabled ids derive only from stored repos`() {
        val repo = mangaRepo(
            baseUrl = "https://raw.githubusercontent.com/Bilalmesk/mihon-extensions/repo",
            fingerprint = bilalmesk.signingKeyFingerprint!!,
        )
        val enabled = CommunityStoreMatcher.enabledIds(
            CommunityStoreCatalog.entries,
            emptyList(),
            listOf(repo),
        )
        enabled shouldBe setOf("bilalmesk")
    }

    private fun animeStore(indexUrl: String, signingKey: String): AnimeExtensionStore {
        return AnimeExtensionStore(
            indexUrl = indexUrl,
            name = "Test",
            badgeLabel = "Test",
            signingKey = signingKey,
            contact = AnimeExtensionStore.Contact(website = "https://example.com", discord = null),
            isLegacy = false,
            extensionListUrl = null,
        )
    }

    private fun mangaRepo(baseUrl: String, fingerprint: String): MangaExtensionStore {
        return MangaExtensionStore(
            indexUrl = "$baseUrl/repo.json",
            name = "Test",
            badgeLabel = "Test",
            signingKey = fingerprint,
            contact = MangaExtensionStore.Contact(website = "https://example.com", discord = null),
            isLegacy = true,
            extensionListUrl = null,
            iconUrl = null,
        )
    }
}

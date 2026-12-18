package mihon.domain.communitystore

import io.kotest.matchers.shouldBe
import mihon.domain.communitystore.model.CommunityStore
import org.junit.jupiter.api.Test

class StoreTrustMatcherTest {

    private fun store(
        id: String,
        side: CommunityStore.Side,
        fingerprint: String?,
    ) = CommunityStore(
        id = id,
        side = side,
        name = id,
        storeUrl = "https://example.invalid/$id",
        signingKeyFingerprint = fingerprint,
        languages = listOf("en"),
        hasVerifiedArabic = false,
        contentTier = CommunityStore.ContentTier.SAFE,
    )

    private val entries = listOf(
        store("manga-store", CommunityStore.Side.MANGA, "AA:BB"),
        store("anime-store", CommunityStore.Side.ANIME, "CC:DD"),
        store("unverified", CommunityStore.Side.MANGA, null),
    )

    @Test
    fun `match is case-insensitive and side-scoped`() {
        StoreTrustMatcher.match("aa:bb", CommunityStore.Side.MANGA, entries)?.id shouldBe "manga-store"
        StoreTrustMatcher.match("AA:BB", CommunityStore.Side.ANIME, entries) shouldBe null
        StoreTrustMatcher.match("cc:dd", CommunityStore.Side.ANIME, entries)?.id shouldBe "anime-store"
    }

    @Test
    fun `blank or unknown hashes never match`() {
        StoreTrustMatcher.match("", CommunityStore.Side.MANGA, entries) shouldBe null
        StoreTrustMatcher.match("  ", CommunityStore.Side.MANGA, entries) shouldBe null
        StoreTrustMatcher.match("ZZ:ZZ", CommunityStore.Side.MANGA, entries) shouldBe null
    }

    @Test
    fun `matches keeps only vouched packages`() {
        val untrusted = listOf(
            "pkg.one" to "AA:BB",
            "pkg.two" to "00:11",
            "pkg.three" to "CC:DD",
        )
        val result = StoreTrustMatcher.matches(untrusted, CommunityStore.Side.MANGA, entries)
        result.map { it.pkgName } shouldBe listOf("pkg.one")
        result.first().store.id shouldBe "manga-store"
    }
}

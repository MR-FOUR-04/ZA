package eu.kanade.tachiyomi.data.backend

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class VerseBackendConfigTest {

    private fun config(url: String, clientId: String = "") = VerseBackendConfig(
        backendUrl = url,
        googleWebClientId = clientId,
    )

    @Test
    fun `https backend url is accepted and normalized`() {
        val config = config("  https://verse-backend.example.workers.dev/  ")
        config.baseUrl shouldBe "https://verse-backend.example.workers.dev"
        config.isConfigured shouldBe true
    }

    @Test
    fun `https scheme is case-insensitive`() {
        config("HTTPS://verse-backend.example.workers.dev").isConfigured shouldBe true
    }

    @Test
    fun `non-https backend url is rejected as unconfigured`() {
        val config = config("http://verse-backend.example.workers.dev")
        config.baseUrl shouldBe ""
        config.isConfigured shouldBe false
        config.isSignInConfigured shouldBe false
    }

    @Test
    fun `malformed backend urls are rejected`() {
        config("").isConfigured shouldBe false
        config("https://").isConfigured shouldBe false
        config("verse-backend.example.workers.dev").isConfigured shouldBe false
        config("https://exa mple.invalid").isConfigured shouldBe false
    }

    @Test
    fun `sign-in needs https and a client id`() {
        config("https://verse-backend.example.workers.dev", "client-id").isSignInConfigured shouldBe true
        config("https://verse-backend.example.workers.dev").isSignInConfigured shouldBe false
        config("http://verse-backend.example.workers.dev", "client-id").isSignInConfigured shouldBe false
    }
}

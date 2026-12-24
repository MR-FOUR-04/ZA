package tachiyomi.domain.backend

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import tachiyomi.domain.backend.model.VerseRemoteConfig
import tachiyomi.domain.backend.model.VerseUpdateLogic
import tachiyomi.domain.backend.model.VerseUpdateLogic.Decision

class VerseUpdateLogicTest {

    private val now = 1_700_000_000_000L

    private fun config(latest: Int = 0, min: Int = 0) = VerseRemoteConfig(
        latestVersionCode = latest,
        minSupportedVersionCode = min,
        downloadUrl = "https://example.invalid/asgardverse.apk",
    )

    @Test
    fun `blocks builds below the minimum supported version`() {
        VerseUpdateLogic.decide(1005, config(latest = 1010, min = 1008), now, 0) shouldBe Decision.BLOCKED
    }

    @Test
    fun `blocking wins over an active snooze`() {
        val snoozedUntil = now + VerseUpdateLogic.SNOOZE_MS
        VerseUpdateLogic.decide(1005, config(latest = 1010, min = 1008), now, snoozedUntil) shouldBe Decision.BLOCKED
    }

    @Test
    fun `soft-prompts builds below latest but at or above minimum`() {
        VerseUpdateLogic.decide(1009, config(latest = 1010, min = 1008), now, 0) shouldBe Decision.SOFT_PROMPT
        VerseUpdateLogic.decide(1008, config(latest = 1010, min = 1008), now, 0) shouldBe Decision.SOFT_PROMPT
    }

    @Test
    fun `snooze suppresses the soft prompt until it expires`() {
        val snoozedUntil = VerseUpdateLogic.snoozeUntil(now)
        VerseUpdateLogic.decide(1009, config(latest = 1010), now + 1, snoozedUntil, 1010) shouldBe Decision.NONE
        VerseUpdateLogic.decide(1009, config(latest = 1010), snoozedUntil, snoozedUntil, 1010) shouldBe
            Decision.SOFT_PROMPT
    }

    @Test
    fun `no prompt when current is at or above latest`() {
        VerseUpdateLogic.decide(1010, config(latest = 1010, min = 1008), now, 0) shouldBe Decision.NONE
        VerseUpdateLogic.decide(1015, config(latest = 1010, min = 1008), now, 0) shouldBe Decision.NONE
    }

    @Test
    fun `no prompt when config is missing or all zeros`() {
        VerseUpdateLogic.decide(1000, null, now, 0) shouldBe Decision.NONE
        VerseUpdateLogic.decide(1000, config(), now, 0) shouldBe Decision.NONE
        VerseUpdateLogic.decide(1000, config(latest = 0, min = 0), now, 0) shouldBe Decision.NONE
    }

    @Test
    fun `checks at most once per day`() {
        VerseUpdateLogic.shouldCheck(now, 0) shouldBe true
        VerseUpdateLogic.shouldCheck(now, now) shouldBe false
        VerseUpdateLogic.shouldCheck(now, now - VerseUpdateLogic.CHECK_INTERVAL_MS + 1) shouldBe false
        VerseUpdateLogic.shouldCheck(now, now - VerseUpdateLogic.CHECK_INTERVAL_MS) shouldBe true
    }

    @Test
    fun `snooze does not hide a newer release than the deferred one`() {
        val snoozedUntil = VerseUpdateLogic.snoozeUntil(now)
        // Deferred 1010; 1011 published during the window prompts again.
        VerseUpdateLogic.decide(1009, config(latest = 1011), now + 1, snoozedUntil, 1010) shouldBe
            Decision.SOFT_PROMPT
        // Legacy snooze with no version bound never suppresses.
        VerseUpdateLogic.decide(1009, config(latest = 1010), now + 1, snoozedUntil, 0) shouldBe
            Decision.SOFT_PROMPT
    }

    @Test
    fun `future last-check stamp does not suppress checks`() {
        VerseUpdateLogic.shouldCheck(now, now + VerseUpdateLogic.CHECK_INTERVAL_MS) shouldBe true
        VerseUpdateLogic.shouldCheck(now, now + 60_000) shouldBe false
    }

    @Test
    fun `snooze lasts three days`() {
        VerseUpdateLogic.snoozeUntil(now) shouldBe now + 3 * 24 * 60 * 60 * 1000L
    }
}

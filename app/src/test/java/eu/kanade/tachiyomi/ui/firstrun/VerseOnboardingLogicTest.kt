package eu.kanade.tachiyomi.ui.firstrun

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class VerseOnboardingLogicTest {

    @Test
    fun `new user gets the full tour after the language picker`() {
        VerseOnboardingLogic.decide(
            languageDone = true,
            oldTourDone = false,
            seenVersion = 0,
        ) shouldBe VerseOnboardingLogic.Gate.FULL_TOUR
    }

    @Test
    fun `language picker goes first and suppresses the gate`() {
        VerseOnboardingLogic.decide(
            languageDone = false,
            oldTourDone = false,
            seenVersion = 0,
        ) shouldBe VerseOnboardingLogic.Gate.NONE
        VerseOnboardingLogic.decide(
            languageDone = false,
            oldTourDone = true,
            seenVersion = 0,
        ) shouldBe VerseOnboardingLogic.Gate.NONE
    }

    @Test
    fun `existing user who finished the old tour gets whats new once`() {
        VerseOnboardingLogic.decide(
            languageDone = true,
            oldTourDone = true,
            seenVersion = 0,
        ) shouldBe VerseOnboardingLogic.Gate.WHATS_NEW
        VerseOnboardingLogic.decide(
            languageDone = true,
            oldTourDone = true,
            seenVersion = 1,
        ) shouldBe VerseOnboardingLogic.Gate.WHATS_NEW
    }

    @Test
    fun `seen current or newer version never nags again`() {
        VerseOnboardingLogic.decide(
            languageDone = true,
            oldTourDone = true,
            seenVersion = VerseOnboardingLogic.CURRENT_VERSION,
        ) shouldBe VerseOnboardingLogic.Gate.NONE
        VerseOnboardingLogic.decide(
            languageDone = true,
            oldTourDone = false,
            seenVersion = VerseOnboardingLogic.CURRENT_VERSION + 1,
        ) shouldBe VerseOnboardingLogic.Gate.NONE
    }

    @Test
    fun `stop counts match the shipped stop lists`() {
        VerseOnboardingLogic.stopCount(
            VerseTourController.Mode.FULL,
        ) shouldBe VerseOnboardingLogic.FULL_STOP_COUNT
        VerseOnboardingLogic.FULL_STOP_COUNT shouldBe 16
        VerseOnboardingLogic.WHATS_NEW_STOP_COUNT shouldBe 4
    }

    @Test
    fun `gate passes only signed in with a username`() {
        VerseOnboardingLogic.gatePassed(
            signedIn = false,
            needsUsername = false,
            signInConfigured = true,
        ) shouldBe false
        VerseOnboardingLogic.gatePassed(
            signedIn = true,
            needsUsername = true,
            signInConfigured = true,
        ) shouldBe false
        VerseOnboardingLogic.gatePassed(
            signedIn = true,
            needsUsername = false,
            signInConfigured = true,
        ) shouldBe true
    }

    @Test
    fun `gate never wedges a build without sign-in configured`() {
        VerseOnboardingLogic.gatePassed(
            signedIn = false,
            needsUsername = false,
            signInConfigured = false,
        ) shouldBe true
    }

    @Test
    fun `no skip and no advance past the gate until it is passed`() {
        VerseOnboardingLogic.canSkip(
            VerseTourController.Mode.FULL,
            gatePassed = false,
        ) shouldBe false
        VerseOnboardingLogic.canSkip(
            VerseTourController.Mode.FULL,
            gatePassed = true,
        ) shouldBe true
        VerseOnboardingLogic.canAdvance(
            VerseTourController.Mode.FULL,
            VerseOnboardingLogic.GATE_STEP,
            gatePassed = false,
        ) shouldBe false
        VerseOnboardingLogic.canAdvance(
            VerseTourController.Mode.FULL,
            VerseOnboardingLogic.GATE_STEP,
            gatePassed = true,
        ) shouldBe true
        // Stops before the gate can still move toward it.
        VerseOnboardingLogic.canAdvance(
            VerseTourController.Mode.FULL,
            0,
            gatePassed = false,
        ) shouldBe true
    }

    @Test
    fun `whats new never gates existing users`() {
        VerseOnboardingLogic.canSkip(
            VerseTourController.Mode.WHATS_NEW,
            gatePassed = false,
        ) shouldBe true
        VerseOnboardingLogic.canAdvance(
            VerseTourController.Mode.WHATS_NEW,
            VerseOnboardingLogic.GATE_STEP,
            gatePassed = false,
        ) shouldBe true
    }
}

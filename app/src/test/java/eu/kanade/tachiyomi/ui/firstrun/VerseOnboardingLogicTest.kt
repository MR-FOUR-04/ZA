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
    fun `page counts match the shipped page lists`() {
        VerseOnboardingLogic.pageCount(
            VerseTourController.Mode.FULL,
        ) shouldBe VerseOnboardingLogic.FULL_PAGE_COUNT
        VerseOnboardingLogic.FULL_PAGE_COUNT shouldBe 12
        VerseOnboardingLogic.WHATS_NEW_PAGE_COUNT shouldBe 4
    }
}

package eu.kanade.tachiyomi.ui.main

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class ChangelogDecisionTest {

    @Test
    fun `fresh install never shows the changelog`() {
        // No previous version recorded: Migrator reports 0 / no migration.
        ChangelogDecision.shouldShow(
            previousVersionCode = 0,
            currentVersionCode = 1069,
            didMigration = false,
            isDebug = false,
        ) shouldBe false
        ChangelogDecision.shouldShow(
            previousVersionCode = 0,
            currentVersionCode = 1069,
            didMigration = true,
            isDebug = false,
        ) shouldBe false
    }

    @Test
    fun `real upgrade shows the changelog`() {
        ChangelogDecision.shouldShow(
            previousVersionCode = 1068,
            currentVersionCode = 1069,
            didMigration = true,
            isDebug = false,
        ) shouldBe true
    }

    @Test
    fun `same version relaunch does not show`() {
        ChangelogDecision.shouldShow(
            previousVersionCode = 1069,
            currentVersionCode = 1069,
            didMigration = false,
            isDebug = false,
        ) shouldBe false
    }

    @Test
    fun `downgrade and debug builds do not show`() {
        ChangelogDecision.shouldShow(
            previousVersionCode = 1070,
            currentVersionCode = 1069,
            didMigration = true,
            isDebug = false,
        ) shouldBe false
        ChangelogDecision.shouldShow(
            previousVersionCode = 1068,
            currentVersionCode = 1069,
            didMigration = true,
            isDebug = true,
        ) shouldBe false
    }
}

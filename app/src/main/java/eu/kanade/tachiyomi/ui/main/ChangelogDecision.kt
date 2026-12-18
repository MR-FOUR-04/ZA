package eu.kanade.tachiyomi.ui.main

/**
 * Decides whether the "Updated to …" changelog dialog appears.
 *
 * A fresh install also runs the initial migration, so [didMigration]
 * alone is not enough: the dialog only makes sense when a previous
 * version was actually recorded and this launch moved past it.
 */
object ChangelogDecision {

    fun shouldShow(
        previousVersionCode: Int,
        currentVersionCode: Int,
        didMigration: Boolean,
        isDebug: Boolean,
    ): Boolean {
        if (isDebug) return false
        if (!didMigration) return false
        return previousVersionCode in 1 until currentVersionCode
    }
}

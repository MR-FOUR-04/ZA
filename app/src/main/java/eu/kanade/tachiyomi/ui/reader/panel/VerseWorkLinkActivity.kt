package eu.kanade.tachiyomi.ui.reader.panel

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import eu.kanade.tachiyomi.ui.main.MainActivity
import tachiyomi.domain.panel.PanelIdentity

/**
 * Handles public panel-card links:
 * `https://asgardverse.com/w/<slug>?t=<exact title>`.
 *
 * The exact title in `t` is preferred (the slug alone is lossy for
 * punctuation and non-Latin titles); older links without `t` fall
 * back to the slug approximated back to a title. Forwarding it as
 * an exact unified-search query with auto-open lands the reader on
 * the work when a single exact match exists across their sources,
 * and on the search results otherwise. Nothing source-specific is
 * ever in the link.
 *
 * The intent filter already restricts scheme/host/path, but the
 * activity is exported, so host and slug are re-validated here:
 * a crafted intent from another app must not drive search.
 */
class VerseWorkLinkActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val data = intent?.data
        val host = data?.host?.lowercase()
        val segments = data?.pathSegments.orEmpty()
        // Anchored path: exactly /w/<slug>, nothing before/after.
        val slug = if (segments.size == 2 && segments[0] == "w") {
            segments[1]
        } else {
            ""
        }
        val valid = data?.scheme == "https" &&
            (host == "asgardverse.com" || host == "www.asgardverse.com") &&
            slug.isNotBlank() && slug.length <= 200
        if (!valid) {
            finish()
            return
        }

        val exactTitle = data.getQueryParameter("t")?.trim()?.take(200).orEmpty()
        val title = exactTitle.ifBlank { PanelIdentity.titleFromSlug(slug) }
        if (title.isBlank()) {
            finish()
            return
        }

        val forward = Intent(applicationContext, MainActivity::class.java).apply {
            action = MainActivity.INTENT_SEARCH
            putExtra(MainActivity.INTENT_SEARCH_QUERY, title)
            putExtra(EXTRA_AUTO_OPEN, true)
            flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_NEW_TASK
        }
        startActivity(forward)
        finish()
    }

    companion object {
        const val EXTRA_AUTO_OPEN = "verse_auto_open"
    }
}

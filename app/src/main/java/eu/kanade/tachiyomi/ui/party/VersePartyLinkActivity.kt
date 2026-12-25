package eu.kanade.tachiyomi.ui.party

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import eu.kanade.tachiyomi.ui.main.MainActivity
import tachiyomi.domain.party.PartyLogic

/**
 * Handles party invite links: `https://asgardverse.com/party/<code>`.
 * The code is re-validated here (exported activity): strict apex
 * host only — `www.` and every other subdomain, userinfo, ports,
 * queries and fragments are rejected; only an exact
 * /party/<6 unambiguous chars> path forwards to the lobby join
 * flow. Joining itself still requires sign-in, the adult gate
 * and the spoiler acknowledgement in the lobby.
 */
class VersePartyLinkActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val data = intent?.data
        val segments = data?.pathSegments.orEmpty()
        // Exact code segment: no hyphens/spaces smuggled into a
        // link (typed codes in the lobby stay lenient).
        val code = if (segments.size == 2 && segments[0] == "party" &&
            segments[1].length == PartyLogic.CODE_LENGTH &&
            segments[1].uppercase().all { it in PartyLogic.CODE_ALPHABET }
        ) {
            segments[1].uppercase()
        } else {
            null
        }
        val valid = data?.scheme == "https" &&
            data.host?.lowercase() == "asgardverse.com" &&
            data.userInfo == null &&
            data.port == -1 &&
            data.query == null &&
            data.fragment == null &&
            code != null
        if (!valid || code == null) {
            finish()
            return
        }

        val forward = Intent(applicationContext, MainActivity::class.java).apply {
            putExtra(MainActivity.EXTRA_PARTY_CODE, code)
            flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_NEW_TASK
        }
        startActivity(forward)
        finish()
    }
}

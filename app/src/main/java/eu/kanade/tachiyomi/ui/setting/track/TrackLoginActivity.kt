package eu.kanade.tachiyomi.ui.setting.track

import android.net.Uri
import androidx.lifecycle.lifecycleScope
import tachiyomi.core.common.util.lang.launchIO

class TrackLoginActivity : BaseOAuthLoginActivity() {

    override fun handleResult(data: Uri?) {
        when (data?.host) {
            "anilist-auth" -> handleAnilist(data)
            "bangumi-auth" -> handleBangumi(data)
            "myanimelist-auth" -> handleMyAnimeList(data)
            "shikimori-auth" -> handleShikimori(data)
            "simkl-auth" -> handleSimkl(data)
            else -> returnToSettings()
        }
    }

    private fun handleAnilist(data: Uri) {
        val regex = "(?:access_token=)(.*?)(?:&)".toRegex()
        val matchResult = regex.find(data.fragment.toString())
        if (matchResult?.groups?.get(1) != null) {
            lifecycleScope.launchIO {
                trackerManager.aniList.login(matchResult.groups[1]!!.value)
                returnToSettings()
            }
        } else {
            // Missing/invalid callback params: not a logout
            // request. Anyone can fire this deep link, so
            // treating it as logout let any app or web page
            // sign the user out of their tracker.
            returnToSettings()
        }
    }

    private fun handleBangumi(data: Uri) {
        val code = data.getQueryParameter("code")
        if (!code.isNullOrBlank()) {
            lifecycleScope.launchIO {
                trackerManager.bangumi.login(code)
                returnToSettings()
            }
        } else {
            // Missing/invalid callback params: not a logout
            // request. Anyone can fire this deep link, so
            // treating it as logout let any app or web page
            // sign the user out of their tracker.
            returnToSettings()
        }
    }

    private fun handleMyAnimeList(data: Uri) {
        val code = data.getQueryParameter("code")
        if (!code.isNullOrBlank()) {
            lifecycleScope.launchIO {
                trackerManager.myAnimeList.login(code)
                returnToSettings()
            }
        } else {
            // Missing/invalid callback params: not a logout
            // request. Anyone can fire this deep link, so
            // treating it as logout let any app or web page
            // sign the user out of their tracker.
            returnToSettings()
        }
    }

    private fun handleShikimori(data: Uri) {
        val code = data.getQueryParameter("code")
        if (!code.isNullOrBlank()) {
            lifecycleScope.launchIO {
                trackerManager.shikimori.login(code)
                returnToSettings()
            }
        } else {
            // Missing/invalid callback params: not a logout
            // request. Anyone can fire this deep link, so
            // treating it as logout let any app or web page
            // sign the user out of their tracker.
            returnToSettings()
        }
    }

    private fun handleSimkl(data: Uri?) {
        val code = data?.getQueryParameter("code")
        if (!code.isNullOrBlank()) {
            lifecycleScope.launchIO {
                trackerManager.simkl.login(code)
                returnToSettings()
            }
        } else {
            // Missing/invalid callback params: not a logout
            // request. Anyone can fire this deep link, so
            // treating it as logout let any app or web page
            // sign the user out of their tracker.
            returnToSettings()
        }
    }
}

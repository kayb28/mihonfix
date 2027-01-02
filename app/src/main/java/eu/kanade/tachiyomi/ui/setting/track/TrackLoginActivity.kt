package eu.kanade.tachiyomi.ui.setting.track

import android.net.Uri
import android.widget.Toast
import androidx.lifecycle.lifecycleScope
import eu.kanade.tachiyomi.data.track.comick.ComickMissingScopesException
import eu.kanade.tachiyomi.util.system.toast
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import logcat.LogPriority
import tachiyomi.core.common.util.system.logcat

class TrackLoginActivity : BaseOAuthLoginActivity() {

    override fun handleResult(uri: Uri) {
        val data = when {
            !uri.encodedQuery.isNullOrBlank() -> uri.encodedQuery
            !uri.encodedFragment.isNullOrBlank() -> uri.encodedFragment
            else -> null
        }
            ?.split("&")
            ?.filter { it.isNotBlank() }
            ?.associate {
                val parts = it.split("=", limit = 2).map<String, String>(Uri::decode)
                parts[0] to parts.getOrNull(1)
            }
            .orEmpty()

        lifecycleScope.launch {
            when (uri.host) {
                "anilist-auth" -> handleAniList(data["access_token"], data["state"])
                "comick-auth" -> handleComick(data["code"], data["state"])
                "bangumi-auth" -> handleBangumi(data["code"], data["state"])
                "mangabaka-auth" -> handleMangaBaka(data["code"], data["state"])
                "myanimelist-auth" -> handleMyAnimeList(data["code"], data["state"])
                "shikimori-auth" -> handleShikimori(data["code"], data["state"])
                "hikka-auth" -> handleHikka(data["reference"])
            }
            returnToSettings()
        }
    }

    // A callback that arrives without the expected parameters (or with a state
    // that does not match the one generated for this login attempt) is ignored:
    // it must never log the user out or bind an account. The deep link is
    // BROWSABLE, so any web page can fire it.
    private suspend fun handleAniList(accessToken: String?, state: String?) {
        if (accessToken == null) {
            logcat(LogPriority.WARN) { "Did not receive access token from AniList OAuth" }
            return
        }
        if (state == null) {
            logcat(LogPriority.WARN) { "Did not receive state parameter from AniList OAuth" }
            return
        }
        if (!trackerManager.aniList.verifyOAuthState(state)) {
            logcat(LogPriority.WARN) { "Received wrong OAuth state back from AniList" }
            return
        }
        trackerManager.aniList.login(accessToken)
    }

    private suspend fun handleBangumi(code: String?, state: String?) {
        if (code == null) {
            logcat(LogPriority.WARN) { "Did not receive code from Bangumi OAuth" }
            return
        }
        if (state == null) {
            logcat(LogPriority.WARN) { "Did not receive state parameter from Bangumi OAuth" }
            return
        }
        if (!trackerManager.bangumi.verifyOAuthState(state)) {
            logcat(LogPriority.WARN) { "Received wrong OAuth state back from Bangumi" }
            return
        }
        trackerManager.bangumi.login(code)
    }

    private suspend fun handleComick(code: String?, state: String?) {
        if (state == null) {
            logcat(LogPriority.WARN) { "Did not receive state parameter from Comick OAuth" }
            return
        }
        if (code != null) {
            if (!trackerManager.comick.verifyOAuthState(state)) {
                logcat(LogPriority.WARN) { "Received wrong OAuth state back from Comick" }
                return
            }
            try {
                trackerManager.comick.login(code)
            } catch (e: ComickMissingScopesException) {
                withContext(Dispatchers.Main) {
                    this@TrackLoginActivity.toast(e.message, Toast.LENGTH_LONG)
                }
                return
            }
        } else {
            trackerManager.comick.logout()
        }
    }

    private suspend fun handleMangaBaka(code: String?, state: String?) {
        if (state == null) {
            logcat(LogPriority.WARN) { "Did not receive state parameter from MangaBaka OAuth" }
            return
        }
        if (code != null) {
            if (!trackerManager.mangaBaka.verifyOAuthState(state)) {
                logcat(LogPriority.WARN) { "Received wrong OAuth state back from MangaBaka" }
                return
            }
            trackerManager.mangaBaka.login(code)
        } else {
            trackerManager.mangaBaka.logout()
        }
    }

    private suspend fun handleMyAnimeList(code: String?, state: String?) {
        if (code == null) {
            logcat(LogPriority.WARN) { "Did not receive code from MyAnimeList OAuth" }
            return
        }
        if (state == null) {
            logcat(LogPriority.WARN) { "Did not receive state parameter from MyAnimeList OAuth" }
            return
        }
        if (!trackerManager.myAnimeList.verifyOAuthState(state)) {
            logcat(LogPriority.WARN) { "Received wrong OAuth state back from MyAnimeList" }
            return
        }
        trackerManager.myAnimeList.login(code)
    }

    private suspend fun handleShikimori(code: String?, state: String?) {
        if (code == null) {
            logcat(LogPriority.WARN) { "Did not receive code from Shikimori OAuth" }
            return
        }
        if (state == null) {
            logcat(LogPriority.WARN) { "Did not receive state parameter from Shikimori OAuth" }
            return
        }
        if (!trackerManager.shikimori.verifyOAuthState(state)) {
            logcat(LogPriority.WARN) { "Received wrong OAuth state back from Shikimori" }
            return
        }
        trackerManager.shikimori.login(code)
    }

    private suspend fun handleHikka(reference: String?) {
        // Hikka's flow has no client-chosen value the provider echoes back (the
        // reference in the authorize URL identifies the client; the callback's
        // reference is issued by Hikka's server), so there is no per-attempt
        // state to verify here. A parameter-less callback is still ignored
        // instead of logging the user out.
        if (reference != null) {
            trackerManager.hikka.login(reference)
        } else {
            logcat(LogPriority.WARN) { "Did not receive reference from Hikka OAuth" }
        }
    }
}

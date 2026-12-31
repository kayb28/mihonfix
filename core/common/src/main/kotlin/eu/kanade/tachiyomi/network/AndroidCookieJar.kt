package eu.kanade.tachiyomi.network

import android.webkit.CookieManager
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl

class AndroidCookieJar : CookieJar {

    private val manager by lazy { CookieManager.getInstance() }

    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        val urlString = url.toString()

        cookies.forEach { manager.setCookie(urlString, it.toString()) }
        if (cookies.any { it.persistent }) manager.flush()
    }

    override fun loadForRequest(url: HttpUrl): List<Cookie> {
        return get(url)
    }

    fun get(url: HttpUrl): List<Cookie> {
        val cookies = manager.getCookie(url.toString())

        return if (cookies != null && cookies.isNotEmpty()) {
            cookies.split(";")
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .mapNotNull { Cookie.parse(url, it) }
        } else {
            emptyList()
        }
    }

    fun remove(url: HttpUrl, cookieNames: List<String>? = null, maxAge: Int = -1): Int {
        val urlString = url.toString()
        val cookies = manager.getCookie(urlString) ?: return 0

        // Trim before comparing, or every cookie but the first is invisible
        val names = cookies.split(";")
            .map { it.trim().substringBefore("=").trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .filter { cookieNames == null || it in cookieNames }
        names.forEach { name ->
            manager.setCookie(urlString, "$name=; Max-Age=$maxAge; Path=/")
            manager.setCookie(urlString, "$name=; Max-Age=$maxAge; Path=/; Domain=${url.host}")
            manager.setCookie(urlString, "$name=; Max-Age=$maxAge")
        }
        if (names.isNotEmpty()) manager.flush()
        return names.size
    }

    fun removeAll() {
        manager.removeAllCookies { manager.flush() }
    }
}

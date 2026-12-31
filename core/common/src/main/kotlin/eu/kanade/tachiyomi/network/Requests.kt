@file:Suppress("FunctionName")

package eu.kanade.tachiyomi.network

import okhttp3.CacheControl
import okhttp3.FormBody
import okhttp3.Headers
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import okhttp3.RequestBody
import kotlin.time.Duration.Companion.minutes

private val DEFAULT_CACHE_CONTROL = CacheControl.Builder().maxAge(10.minutes).build()

// Identity-bearing or non-GET requests never use the shared disk cache
private val NO_STORE_CACHE_CONTROL = CacheControl.Builder().noStore().build()
private val DEFAULT_HEADERS = Headers.Builder().build()
private val DEFAULT_BODY: RequestBody = FormBody.Builder().build()

fun GET(
    url: String,
    headers: Headers = DEFAULT_HEADERS,
    cache: CacheControl = DEFAULT_CACHE_CONTROL,
): Request {
    return GET(url.toHttpUrl(), headers, cache)
}

/**
 * @since extensions-lib 1.4
 */
fun GET(
    url: HttpUrl,
    headers: Headers = DEFAULT_HEADERS,
    cache: CacheControl = DEFAULT_CACHE_CONTROL,
): Request {
    val identityBearing = headers["Authorization"] != null || headers["Cookie"] != null
    return Request.Builder()
        .url(url)
        .headers(headers)
        .cacheControl(if (identityBearing) NO_STORE_CACHE_CONTROL else cache)
        .build()
}

fun POST(
    url: String,
    headers: Headers = DEFAULT_HEADERS,
    body: RequestBody = DEFAULT_BODY,
    cache: CacheControl = DEFAULT_CACHE_CONTROL,
): Request {
    return Request.Builder()
        .url(url)
        .post(body)
        .headers(headers)
        // max-age on non-GET only invites stale acceptance; ignore [cache]
        .cacheControl(NO_STORE_CACHE_CONTROL)
        .build()
}

fun PUT(
    url: String,
    headers: Headers = DEFAULT_HEADERS,
    body: RequestBody = DEFAULT_BODY,
    cache: CacheControl = DEFAULT_CACHE_CONTROL,
): Request {
    return Request.Builder()
        .url(url)
        .put(body)
        .headers(headers)
        // max-age on non-GET only invites stale acceptance; ignore [cache]
        .cacheControl(NO_STORE_CACHE_CONTROL)
        .build()
}

fun DELETE(
    url: String,
    headers: Headers = DEFAULT_HEADERS,
    body: RequestBody = DEFAULT_BODY,
    cache: CacheControl = DEFAULT_CACHE_CONTROL,
): Request {
    return Request.Builder()
        .url(url)
        .delete(body)
        .headers(headers)
        // max-age on non-GET only invites stale acceptance; ignore [cache]
        .cacheControl(NO_STORE_CACHE_CONTROL)
        .build()
}

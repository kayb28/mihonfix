package eu.kanade.tachiyomi.network.interceptor

import okhttp3.Interceptor
import okhttp3.Response

class UserAgentInterceptor(
    private val defaultUserAgentProvider: () -> String,
    private val userAgentOverrideProvider: (String) -> String? = { null },
) : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        val originalRequest = chain.request()
        val override = userAgentOverrideProvider(originalRequest.url.host)?.takeIf { it.isNotBlank() }

        return when {
            override != null -> {
                val newRequest = originalRequest
                    .newBuilder()
                    .removeHeader("User-Agent")
                    .addHeader("User-Agent", override)
                    .build()
                chain.proceed(newRequest)
            }
            originalRequest.header("User-Agent").isNullOrEmpty() -> {
                val newRequest = originalRequest
                    .newBuilder()
                    .removeHeader("User-Agent")
                    .addHeader("User-Agent", defaultUserAgentProvider())
                    .build()
                chain.proceed(newRequest)
            }
            else -> chain.proceed(originalRequest)
        }
    }
}

package eu.kanade.tachiyomi.network

import android.content.Context
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import eu.kanade.tachiyomi.network.interceptor.CloudflareInterceptor
import eu.kanade.tachiyomi.network.interceptor.DomainOverrideInterceptor
import eu.kanade.tachiyomi.network.interceptor.HostFallbackSummary
import eu.kanade.tachiyomi.network.interceptor.RecordedSearchOutcome
import eu.kanade.tachiyomi.network.interceptor.UncaughtExceptionInterceptor
import eu.kanade.tachiyomi.network.interceptor.UserAgentInterceptor
import eu.kanade.tachiyomi.network.interceptor.WebViewFetchFallbackInterceptor
import fork.core.network.DomainOverrideHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import mihon.core.metro.AppCoroutineScope
import okhttp3.Cache
import okhttp3.CacheControl
import okhttp3.Dns
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import java.io.File
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

@Inject
@SingleIn(AppScope::class)
class NetworkHelper(
    @AppCoroutineScope private val scope: CoroutineScope,
    private val context: Context,
    private val preferences: NetworkPreferences,
    private val domainOverrideStore: DomainOverrideStore,
) {

    val cookieJar = AndroidCookieJar()

    // The shared disk cache behind [client]. Kept as a property so its entries
    // can be evicted on demand (see [clearNetworkCache]).
    private val networkCache = Cache(
        directory = File(context.cacheDir, "network_cache"),
        maxSize = 5L * 1024 * 1024, // 5 MiB
    )

    // D3: the ONE domain-override helper, shared by the OkHttp interceptor and the
    // WebView fallback path (both callers get the same rules and the same rewrite).
    // T-15.10 pilot: the helper decides in :fork-core; the store (this side) feeds it
    // through the lookup port — one adapter line, no semantic change.
    private val domainOverride = DomainOverrideHelper(domainOverrideStore::targetFor)

    // Logging/DoH prefs read per request/lookup, not frozen in lazy client
    private fun loggingInterceptor(redact: Boolean) = HttpLoggingInterceptor().apply {
        level = HttpLoggingInterceptor.Level.HEADERS
        if (redact) {
            listOf(
                "Authorization",
                "Auth",
                "Cookie",
                "Set-Cookie",
                "Proxy-Authorization",
                "X-Api-Key",
            ).forEach(::redactHeader)
        }
    }
    private val redactedLogging by lazy { loggingInterceptor(true) }
    private val plainLogging by lazy { loggingInterceptor(false) }
    private val dohLock = Any()

    @Volatile
    private var cachedDoh: Pair<Int, Dns>? = null

    private fun currentDns(): Dns {
        val provider = preferences.dohProvider.get()
        cachedDoh?.takeIf { it.first == provider }?.let { return it.second }
        return synchronized(dohLock) {
            cachedDoh?.takeIf { it.first == provider }?.let { return@synchronized it.second }
            // Fresh builder: DoH inherits no cookie jar, cache or interceptors
            val builder = OkHttpClient.Builder()
                .connectTimeout(30.seconds)
                .readTimeout(30.seconds)
                .callTimeout(2.minutes)
            when (provider) {
                PREF_DOH_CLOUDFLARE -> builder.dohCloudflare()
                PREF_DOH_GOOGLE -> builder.dohGoogle()
                PREF_DOH_ADGUARD -> builder.dohAdGuard()
                PREF_DOH_QUAD9 -> builder.dohQuad9()
                PREF_DOH_ALIDNS -> builder.dohAliDNS()
                PREF_DOH_DNSPOD -> builder.dohDNSPod()
                PREF_DOH_360 -> builder.doh360()
                PREF_DOH_QUAD101 -> builder.dohQuad101()
                PREF_DOH_MULLVAD -> builder.dohMullvad()
                PREF_DOH_CONTROLD -> builder.dohControlD()
                PREF_DOH_NJALLA -> builder.dohNajalla()
                PREF_DOH_SHECAN -> builder.dohShecan()
                else -> return@synchronized Dns.SYSTEM
            }
            builder.build().dns.also { cachedDoh = provider to it }
        }
    }

    private fun clientBuilder(): OkHttpClient.Builder = run {
        val builder = OkHttpClient.Builder()
            .cookieJar(cookieJar)
            .connectTimeout(30.seconds)
            .readTimeout(30.seconds)
            .callTimeout(2.minutes)
            .cache(networkCache)
            .addInterceptor(UncaughtExceptionInterceptor())
            .addInterceptor(UserAgentInterceptor(::defaultUserAgentProvider))
            .addInterceptor(DomainOverrideInterceptor(domainOverride))

        builder.dns { hostname -> currentDns().lookup(hostname) }
        // Identity-bearing requests never use the shared disk cache. This must
        // be a NETWORK interceptor: as an application interceptor it ran before
        // the cookie jar's Bridge (which adds the Cookie header downstream) and
        // before the auth interceptors trackers append on derived clients, so
        // it inspected requests that did not carry their identity headers yet
        // and let their responses be stored. Network interceptors run after
        // every application interceptor and after the Bridge, so the headers
        // are all in place here.
        builder.addNetworkInterceptor(
            Interceptor { chain ->
                val request = chain.request()
                if (request.header("Authorization") == null && request.header("Cookie") == null) {
                    chain.proceed(request)
                } else {
                    chain.proceed(
                        request.newBuilder()
                            .cacheControl(CacheControl.Builder().noStore().build())
                            .build(),
                    )
                }
            },
        )
        builder.addNetworkInterceptor(
            Interceptor { chain ->
                when {
                    !preferences.verboseLogging.get() -> chain.proceed(chain.request())
                    preferences.redactSensitiveHeaders.get() -> redactedLogging.intercept(chain)
                    else -> plainLogging.intercept(chain)
                }
            },
        )
        builder
    }

    // Registro del motor: the fallback interceptor is kept in a lazy of its own
    // so the source probe can read its per-host record; the client below uses
    // the same single instance.
    private val webViewFallbackLazy = lazy {
        WebViewFetchFallbackInterceptor(
            context,
            cookieJar,
            scope,
            ::defaultUserAgentProvider,
            preferences,
            domainOverride,
        )
    }
    private val webViewFallback: WebViewFetchFallbackInterceptor by webViewFallbackLazy

    val client: OkHttpClient by lazy {
        clientBuilder()
            .addInterceptor(
                CloudflareInterceptor(context, cookieJar, scope, ::defaultUserAgentProvider),
            )
            .addInterceptor(webViewFallback)
            .build()
    }

    /**
     * Evicts every entry of the shared HTTP cache. Responses stored while the
     * noStore guard could not see identity headers may include authenticated
     * ones; this is the way to purge them.
     */
    suspend fun clearNetworkCache() {
        withContext(Dispatchers.IO) {
            networkCache.evictAll()
        }
    }

    /**
     * Registro del motor: the WebView fallback's per-host record, for the source
     * probe's engine log. Empty until the client (and with it the fallback) has
     * been built — asking for the log never builds the engine.
     */
    fun webViewFallbackUsage(): List<HostFallbackSummary> =
        if (webViewFallbackLazy.isInitialized()) webViewFallback.fallbackUsageReport() else emptyList()

    /**
     * Registro del motor: when the persisted fallback record's period began,
     * for the engine log's scope line. Null while the record is empty — and
     * until the fallback has been built, like [webViewFallbackUsage].
     */
    fun webViewFallbackPeriodStart(): Long? =
        if (webViewFallbackLazy.isInitialized()) webViewFallback.fallbackUsagePeriodStart() else null

    /**
     * Registro del motor: records the search layer's outcome for [host] — how
     * many titles the source's extension read, or the error its read ended
     * with — so the engine log can join what the fallback did with what the
     * extension made of it. Dropped while the fallback has not been built:
     * with no engine record there is nothing to join the outcome to.
     */
    fun recordSearchOutcome(host: String, results: Int?, errorKind: String?) {
        if (!webViewFallbackLazy.isInitialized()) return
        webViewFallback.recordSearchOutcome(
            host,
            RecordedSearchOutcome(
                results = results,
                errorKind = errorKind,
                atMs = System.currentTimeMillis(),
            ),
        )
    }

    /**
     * @deprecated Since extension-lib 1.5
     */
    @Deprecated("The regular client handles Cloudflare by default")
    @Suppress("UNUSED")
    val cloudflareClient: OkHttpClient get() = client

    fun defaultUserAgentProvider() = preferences.defaultUserAgent.get().trim()
}

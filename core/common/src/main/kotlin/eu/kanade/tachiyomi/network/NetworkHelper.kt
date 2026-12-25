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
import mihon.core.metro.AppCoroutineScope
import okhttp3.Cache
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
    private val userAgentOverrideStore: UserAgentOverrideStore,
) {

    val cookieJar = AndroidCookieJar()

    // D3: the ONE domain-override helper, shared by the OkHttp interceptor and the
    // WebView fallback path (both callers get the same rules and the same rewrite).
    // T-15.10 pilot: the helper decides in :fork-core; the store (this side) feeds it
    // through the lookup port — one adapter line, no semantic change.
    private val domainOverride = DomainOverrideHelper(domainOverrideStore::targetFor)

    private fun clientBuilder(): OkHttpClient.Builder = run {
        val builder = OkHttpClient.Builder()
            .cookieJar(cookieJar)
            .connectTimeout(30.seconds)
            .readTimeout(30.seconds)
            .callTimeout(2.minutes)
            .cache(
                Cache(
                    directory = File(context.cacheDir, "network_cache"),
                    maxSize = 5L * 1024 * 1024, // 5 MiB
                ),
            )
            .addInterceptor(UncaughtExceptionInterceptor())
            .addInterceptor(
                UserAgentInterceptor(::defaultUserAgentProvider, userAgentOverrideStore::userAgentFor),
            )
            .addInterceptor(DomainOverrideInterceptor(domainOverride))

        if (preferences.verboseLogging.get()) {
            val httpLoggingInterceptor = HttpLoggingInterceptor().apply {
                level = HttpLoggingInterceptor.Level.HEADERS
                if (preferences.redactSensitiveHeaders.get()) {
                    redactHeader("Authorization")
                    redactHeader("Auth")
                }
            }
            builder.addNetworkInterceptor(httpLoggingInterceptor)
        }

        when (preferences.dohProvider.get()) {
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
            else -> builder
        }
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

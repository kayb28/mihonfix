package fork.core.census

/**
 * Censo de fuentes con WebView (owner's order, 2026-12-21): the pure classification of
 * ONE source's home-page load in a REAL browser view. The app drives the WebView and
 * collects the raw signals; this policy only judges them, so the verdict rules are
 * unit-testable on the JVM.
 *
 * Why a browser view (owner's device reality): a plain HTTP census from a datacenter
 * network mislabels living sources — Cloudflare and DDoS-Guard walls, empty replies
 * and cut transfers hit datacenter IPs regardless of the site's health. From the
 * phone, on a residential connection, with JavaScript running, the same sites open
 * the way they open for the user. What even the browser cannot settle stays visibly
 * unsettled here: a challenge that needs a human tap classifies as [DESAFIO], never
 * as dead.
 *
 * The classes, in the order the evidence is weighed:
 *  - [SIN_SITIO]: the source declares no home URL (local servers, user-configured).
 *  - [TIMEOUT] / [ERROR]: the load never produced a page; the raw error text travels
 *    with the row, because «no answer from this network» is not «dead».
 *  - [DESAFIO]: a bot-wall page (Cloudflare, DDoS-Guard…) that did not lift in the
 *    waiting window. The site may be perfectly alive behind it.
 *  - [TOMADA]: the domain now serves someone else's content — it redirects to a
 *    parked or betting page, or serves betting content in place. The scan is gone
 *    from that domain whatever the extension expects.
 *  - [ESTACIONADA]: the domain itself answers with a parked / for-sale page.
 *  - [REDIRIGE]: the site moved to another host (the final URL is in the report);
 *    the extension points at the old address and lives off the redirect.
 *  - [CARGO]: the page loaded on its own host with no contradicting signal. This is
 *    «no sign of a problem», not a proof that the source's parsing still works.
 */
enum class SourceCensusClass {
    SIN_SITIO,
    CARGO,
    DESAFIO,
    REDIRIGE,
    TOMADA,
    ESTACIONADA,
    ERROR,
    TIMEOUT,
}

/** The raw signals of one WebView load, exactly as the app observed them. */
data class SourceCensusProbe(
    val requestedUrl: String,
    val finalUrl: String? = null,
    val title: String? = null,
    val theme: String? = null,
    val visibleText: String? = null,
    val errorMessage: String? = null,
    val timedOut: Boolean = false,
)

object SourceCensusPolicy {

    fun classify(probe: SourceCensusProbe): SourceCensusClass {
        if (probe.requestedUrl.isBlank()) return SourceCensusClass.SIN_SITIO
        if (probe.timedOut) return SourceCensusClass.TIMEOUT
        if (probe.errorMessage != null) return SourceCensusClass.ERROR
        val title = probe.title.orEmpty().lowercase()
        val text = probe.visibleText.orEmpty().lowercase()
        if (CHALLENGE_MARKERS.any { it in title || it in text }) return SourceCensusClass.DESAFIO
        val moved = probe.finalUrl != null && hostOf(probe.finalUrl) != hostOf(probe.requestedUrl)
        val parked = PARKED_MARKERS.any { it in title || it in text }
        val betting = BETTING_MARKERS.any { it in title || it in text }
        return when {
            moved && (parked || betting) -> SourceCensusClass.TOMADA
            moved -> SourceCensusClass.REDIRIGE
            parked -> SourceCensusClass.ESTACIONADA
            betting -> SourceCensusClass.TOMADA
            else -> SourceCensusClass.CARGO
        }
    }

    fun needsScreenshot(censusClass: SourceCensusClass): Boolean = when (censusClass) {
        SourceCensusClass.DESAFIO,
        SourceCensusClass.REDIRIGE,
        SourceCensusClass.TOMADA,
        SourceCensusClass.ESTACIONADA,
        SourceCensusClass.ERROR,
        SourceCensusClass.TIMEOUT,
        -> true
        SourceCensusClass.CARGO,
        SourceCensusClass.SIN_SITIO,
        -> false
    }

    /** Host for comparison: scheme and path stripped, lowercased, one leading «www.» removed. */
    internal fun hostOf(url: String): String {
        val withoutScheme = url.substringAfter("://", url)
        val host = withoutScheme.substringBefore("/").substringBefore(":").lowercase()
        return host.removePrefix("www.")
    }

    private val CHALLENGE_MARKERS = listOf(
        "just a moment",
        "attention required",
        "checking your browser",
        "verifying you are human",
        "please wait a few seconds",
        "ddos-guard",
    )

    private val PARKED_MARKERS = listOf(
        "site ready",
        "nothing has been published",
        "domain for sale",
        "buy this domain",
        "this domain is for sale",
        "parked domain",
        "dominio en venta",
    )

    /** Strong betting markers only: the words that never headline a manga catalogue. */
    private val BETTING_MARKERS = listOf(
        "taruhan",
        "judi online",
        "slot online",
        "casino online",
        "online betting",
        "apuestas online",
        "bola online",
        "situs slot",
    )
}

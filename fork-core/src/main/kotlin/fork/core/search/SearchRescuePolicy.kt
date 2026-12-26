package fork.core.search

/**
 * Segunda pasada tranquila: which first-pass search failures earn calm retries once
 * the mass search settles. The owner's evidence (source probe rounds + his captures,
 * 2026-12-16): sources that answer fine when called on their own die inside the real
 * search with crowd failures — the anti-bot solver giving up, waits timing out — while
 * genuinely dead sources fail the same way alone or in the crowd. Only the crowd
 * failures are rescuable; retrying a dead domain, a gone link or a broken parser in
 * calm conditions buys nothing.
 *
 * The classifier reads the failure's class name and message (the search layer only
 * holds a [Throwable]):
 *  - the fork's own Cloudflare bypass exception (it carries no message);
 *  - a timeout (the request starved in the crowd's queues) — the transport does
 *    not always raise a SocketTimeoutException for that: the owner's run of
 *    2026-12-25 shows starved requests surfacing as a plain IOException or an
 *    InterruptedIOException whose whole message is «timeout», and the failure
 *    report already calls those AHOGO while this gate let them fall through;
 *  - any failure whose message names Cloudflare (the extensions' bypass helper
 *    reports «Fallo al evitar Cloudflare» / "Failed to bypass Cloudflare");
 *  - the WebView wait expiring ("Timed out waiting for WebView after 20s", thrown by
 *    the extensions' WebView machinery when every solver is busy);
 *  - a transient gateway failure: the fork's HttpException carrying «HTTP error
 *    502», «HTTP error 503», «HTTP error 504» or «HTTP error 522». Those four
 *    codes mean the site's gateway stumbled for a moment, not that the site is
 *    gone — the owner's Comico.moe capture (2026-12-25) failed the whole run on
 *    a single 502 while the site answered 200 minutes later. The 522 is
 *    Cloudflare declaring that the origin did not answer in time — the same
 *    gateway stumble, not a verdict from the site — and the owner's run of
 *    2026-12-25 16:36 left LectorTMO, MangaOni and Qtoon out on a single
 *    attempt with that code.
 * Everything else — the remaining HTTP errors (a 404 or 403 is the site's verdict,
 * not a stumble), DNS failures, parse errors, extension bugs — is NOT rescuable
 * and keeps its first-pass verdict.
 *
 * Attempt budget ([maxRescueAttempts]): the crowd failures earn ONE calm retry —
 * except the Cloudflare-bypass failures, which earn one EXTRA (the owner's call,
 * 2026-12-16): whether the bypass solver gets through is timing-dependent in a way
 * a starved socket is not, so its failures get a second calm chance before the
 * source keeps its Error.
 */
object SearchRescuePolicy {

    /** Calm retries a crowd failure earns. */
    const val DEFAULT_ATTEMPTS = 1

    /** Calm retries a Cloudflare-bypass failure earns: the default plus one extra. */
    const val CLOUDFLARE_ATTEMPTS = 2

    /** The gateway codes that mean a momentary stumble, never a verdict. */
    private val TRANSIENT_GATEWAY_CODES = setOf(502, 503, 504, 522)

    /** How a starved request names itself in a message when its class does not. */
    private val TIMEOUT_HINTS = listOf("timeout", "timed out")

    /** The fork's HttpException message shape: «HTTP error <code>». */
    private val HTTP_ERROR_CODE = Regex("""HTTP error (\d{3})(?!\d)""")

    fun isRescuable(errorClassName: String, errorMessage: String?): Boolean {
        if (isCloudflareFailure(errorClassName, errorMessage)) return true
        if (isTimeoutFailure(errorClassName, errorMessage)) return true
        if (errorMessage.orEmpty().contains("waiting for WebView", ignoreCase = true)) return true
        if (isTransientGatewayFailure(errorClassName, errorMessage)) return true
        return false
    }

    /**
     * A request that starved in the crowd: a socket timeout class, any class
     * whose name says timeout, or a message that names one. The report's
     * classifier reads this same test for its AHOGO kind, so what the report
     * calls a drowned source is exactly what this gate rescues.
     */
    fun isTimeoutFailure(errorClassName: String, errorMessage: String?): Boolean {
        if (errorClassName.endsWith("SocketTimeoutException")) return true
        if (errorClassName.contains("Timeout", ignoreCase = true)) return true
        val message = errorMessage.orEmpty()
        return TIMEOUT_HINTS.any { message.contains(it, ignoreCase = true) }
    }

    /** How many calm retries a failure earns: 0 when it is not rescuable at all. */
    fun maxRescueAttempts(errorClassName: String, errorMessage: String?): Int {
        if (!isRescuable(errorClassName, errorMessage)) return 0
        return if (isCloudflareFailure(errorClassName, errorMessage)) CLOUDFLARE_ATTEMPTS else DEFAULT_ATTEMPTS
    }

    /** A failure of the Cloudflare bypass itself — its exception class, or its name in the message. */
    fun isCloudflareFailure(errorClassName: String, errorMessage: String?): Boolean =
        errorClassName.endsWith("CloudflareBypassException") ||
            errorMessage.orEmpty().contains("cloudflare", ignoreCase = true)

    /**
     * A transient gateway failure: the fork's HttpException (and only that class)
     * carrying one of the [TRANSIENT_GATEWAY_CODES]. Any other code is the site's
     * verdict; the same message on any other class is not this failure.
     */
    fun isTransientGatewayFailure(errorClassName: String, errorMessage: String?): Boolean {
        if (!errorClassName.endsWith("HttpException")) return false
        val code = HTTP_ERROR_CODE.find(errorMessage.orEmpty())
            ?.groupValues?.get(1)?.toIntOrNull() ?: return false
        return code in TRANSIENT_GATEWAY_CODES
    }
}

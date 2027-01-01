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
 *  - a socket timeout (the request starved in the crowd's queues);
 *  - any failure whose message names Cloudflare (the extensions' bypass helper
 *    reports «Fallo al evitar Cloudflare» / "Failed to bypass Cloudflare");
 *  - the WebView wait expiring ("Timed out waiting for WebView after 20s", thrown by
 *    the extensions' WebView machinery when every solver is busy).
 * Everything else — HTTP errors, DNS failures, parse errors, extension bugs — is NOT
 * rescuable and keeps its first-pass verdict.
 *
 * The widening of 2026-12-25 (generic timeouts and the 502/503/504/522 gateway
 * codes rescuable) was reverted on 2027-01-01 by the differential diagnosis of
 * the migrar-uno regression (fork.87→fork.92): once the per-source deadline of
 * 2026-12-28 existed, the gate rescued the deadline's own manufactured
 * timeouts and every gateway stumble, re-running the whole per-source
 * pipeline in the calm pass and stretching runs past ten minutes. The wide
 * reading of timeouts survives only in [isTimeoutFailure], which the failure
 * report uses to CLASSIFY a source as drowned (AHOGO) — it no longer opens
 * this gate.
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

    /** How a starved request names itself in a message when its class does not. */
    private val TIMEOUT_HINTS = listOf("timeout", "timed out")

    fun isRescuable(errorClassName: String, errorMessage: String?): Boolean {
        if (isCloudflareFailure(errorClassName, errorMessage)) return true
        if (errorClassName.endsWith("SocketTimeoutException")) return true
        if (errorMessage.orEmpty().contains("waiting for WebView", ignoreCase = true)) return true
        return false
    }

    /**
     * A request that starved in the crowd: a socket timeout class, any class
     * whose name says timeout, or a message that names one. The failure
     * report's classifier reads this test for its AHOGO kind. Since the
     * 2027-01-01 reversion this test only CLASSIFIES: it no longer opens
     * the rescue gate (see the note in the file header).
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
}

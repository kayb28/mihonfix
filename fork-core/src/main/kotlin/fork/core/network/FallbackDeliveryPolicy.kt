package fork.core.network

/**
 * P2 (auditoría Situs, hallazgo 2): a WebView substitute that itself carries a
 * trigger code (403/429/…) used to count as a delivered success — no cooldown,
 * warm pool and first-success toast fed by the wall itself — and on the
 * exception route it re-entered the interceptor and fired a second fallback
 * in the same call (a POST could run three times). This pure policy decides
 * what a substitute means by its CODE, not by its existence: «delivered as
 * success» only when the code leaves the trigger set as a real success.
 * 404/410 are delivered to the caller (a genuine gone is information) but
 * never count as success and still cool the host down. A non-trigger 4xx
 * (e.g. 400) is a genuine answer the fallback did not make worse: delivered,
 * no success counted, no cooldown. The anti-reentry half lives in
 * [FallbackCallGuard]: at most one fallback attempt per call, both routes.
 */
object FallbackDeliveryPolicy {

    enum class Decision {
        /** 2xx/3xx: deliver, count success, warm pool and toast allowed. */
        DELIVER_SUCCESS,

        /** 404/410: deliver to the caller, no success counted, host cools down. */
        DELIVER_COOL,

        /** Non-trigger 4xx: deliver, no success counted, no cooldown. */
        DELIVER_NEUTRAL,

        /**
         * Trigger code (or no substitute at all): close the substitute, the
         * caller surfaces its original response/exception, host cools down.
         */
        REJECT_COOL,
    }

    /**
     * @param substituteCode the WebView substitute's HTTP code, or null when
     * the fallback produced nothing.
     * @param triggerCodes the codes that trigger the fallback (the engine's
     * FALLBACK_CODES); a substitute still carrying one of them is the wall
     * answering again, not a rescue.
     */
    fun decide(substituteCode: Int?, triggerCodes: Set<Int>): Decision = when {
        substituteCode == null -> Decision.REJECT_COOL
        substituteCode in 200..399 -> Decision.DELIVER_SUCCESS
        substituteCode == 404 || substituteCode == 410 -> Decision.DELIVER_COOL
        substituteCode in triggerCodes -> Decision.REJECT_COOL
        else -> Decision.DELIVER_NEUTRAL
    }
}

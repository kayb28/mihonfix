package fork.core.network

/**
 * P5 (auditoría Situs, bloque G): the bridge dispatcher demanded data
 * exactly «fail», but the legacy challenge listener sends «fail|<key>» —
 * it never matched, fell through to the fetch handler and was lost, so the
 * legacy abort was dead and its key check unreachable. The other way
 * round, a bare «fail» was accepted whenever the isolated world was in
 * use, but the dispatcher could not tell which bridge it came from: any
 * page script could post «fail» through the page-world delivery bridge
 * and abort the fallback. Dead for the legitimate sender, open to the
 * forged one. This pure classifier parses the session key first and
 * decides by data × key × bridge origin; the fetch protocol is untouched.
 */
object BridgeMessagePolicy {

    /** Which bridge a message arrived through. */
    enum class Origin {
        /** Delivery bridge in the page world: reachable by page scripts. */
        PAGE_WORLD,

        /** Challenge bridge in the isolated world: unreachable from page code. */
        ISOLATED_WORLD,

        /** Legacy addJavascriptInterface bridge: injected into all frames. */
        LEGACY,
    }

    sealed interface Decision {
        /** A legitimate challenge event: abort with this event name. */
        data class Abort(val event: String) : Decision

        /** Forged, unkeyed or wrong-key challenge event: never aborts. */
        data object Ignore : Decision

        /** Not a challenge event: fetch protocol data, handled as before. */
        data object Fetch : Decision
    }

    private val CHALLENGE_EVENTS = setOf("interactiveBegin", "fail")

    fun classify(data: String?, sessionKey: String, origin: Origin): Decision {
        if (data.isNullOrBlank()) return Decision.Ignore
        // Key first: «event|<key>» is the legitimate legacy form.
        val keySuffix = "|$sessionKey"
        if (data.endsWith(keySuffix)) {
            val event = data.removeSuffix(keySuffix)
            return if (event in CHALLENGE_EVENTS) Decision.Abort(event) else Decision.Ignore
        }
        if (data in CHALLENGE_EVENTS) {
            // Bare events are only trustworthy from the isolated world,
            // which page scripts cannot reach.
            return if (origin == Origin.ISOLATED_WORLD) {
                Decision.Abort(data)
            } else {
                Decision.Ignore
            }
        }
        // «event|<wrong key>» is a forged or stale abort attempt.
        val prefix = data.substringBefore('|')
        if (prefix in CHALLENGE_EVENTS && '|' in data) return Decision.Ignore
        return Decision.Fetch
    }
}

package fork.core.repair

/**
 * T-15.5 / reparador (fila «Reparador: mostrar el MOTIVO del fallo»): the pure
 * classification of WHY a repair pass failed. The item statuses SEARCH_ERROR and FAILED
 * used to render a bare label («Fallo» / «Error de búsqueda») that passed a network
 * outage off as indistinguishable from a dead link; this policy classifies the captured
 * error into a kind the UI can name, while keeping the raw technical message for the
 * report the user can send himself (no servers involved).
 *
 * Pure JVM, no Android — the app passes the caught Throwable; fork-core only reads its
 * class name and message. Classification order (first match wins):
 *  1. HTTP 404/410 — the LINK is gone («enlace caído»): the entry was removed.
 *  2. any other HTTP 4xx or a 5xx — the SOURCE is down («fuente caída»): the site is
 *     failing or refusing us (503, 403, 429…; only 404/410 mean the link itself died).
 *  3. timeout — the source never answered in time.
 *  4. no connectivity — the device cannot reach the network at all.
 *  5. anything else — UNKNOWN, with the technical message as the only clue.
 */
enum class RepairFailureKind {
    /** HTTP 404/410: the entry itself is gone — «enlace caído». */
    LINK_DOWN,

    /** HTTP (5xx or other 4xx): the site is failing or refusing — «fuente caída». */
    SOURCE_DOWN,

    /** The device has no connectivity — «sin conexión». */
    NO_CONNECTION,

    /** The source never answered in time — «tiempo de espera agotado». */
    TIMEOUT,

    /** Not classifiable from the message — the technical message is the only clue. */
    UNKNOWN,
}

/** The classified reason of one failed item: its kind plus the raw technical message. */
data class RepairFailureReason(
    val kind: RepairFailureKind,
    val technicalMessage: String,
)

object RepairFailureReasonPolicy {

    /**
     * An HTTP status code the message carries as an ERROR. The fork's own
     * eu.kanade.tachiyomi.network.HttpException renders «HTTP error <code>»; sources
     * and upstream clients also throw bare forms («404 Not Found», «HTTP 503»).
     * A word-bounded 4xx/5xx number is accepted: in an exception message it is an HTTP
     * code far more often than anything else, and the worst case of a misread is one
     * wrong label next to the exact technical message.
     */
    private val HTTP_CODE = Regex("""(?i)\bhttp(?:\s+error)?[^\d]{0,20}?((4\d\d)|(5\d\d))\b""")

    /** Fallback for messages that carry nothing but the code with its classic phrase. */
    private val BARE_HTTP_CODE = Regex("""(?i)\b(4\d\d|5\d\d)\b""")

    private val TIMEOUT_HINTS = listOf("timeout", "timed out", "tiempo de espera")
    private val NO_CONNECTION_CLASSES = setOf("UnknownHostException", "ConnectException")
    private val NO_CONNECTION_HINTS = listOf(
        "unable to resolve",
        "no address associated",
        "failed to connect",
        "connection refused",
        "no connection",
        "sin conexión",
    )

    /**
     * Classifies the error caught by a repair pass. `null` (no error was captured —
     * only the item-level verdict exists, e.g. every cross source timed out) is
     * UNKNOWN: honest, never a guess.
     */
    fun classify(error: Throwable?): RepairFailureReason {
        if (error == null) return RepairFailureReason(RepairFailureKind.UNKNOWN, "")
        val message = error.message?.trim().orEmpty()
        val className = error::class.simpleName.orEmpty()
        val kind = when {
            httpCode(message) in LINK_DOWN_CODES -> RepairFailureKind.LINK_DOWN
            httpCode(message) != null -> RepairFailureKind.SOURCE_DOWN
            TIMEOUT_HINTS.any { message.contains(it, ignoreCase = true) } ||
                className.contains("Timeout", ignoreCase = true)
            -> RepairFailureKind.TIMEOUT

            NO_CONNECTION_CLASSES.contains(className) ||
                NO_CONNECTION_HINTS.any { message.contains(it, ignoreCase = true) }
            -> RepairFailureKind.NO_CONNECTION

            else -> RepairFailureKind.UNKNOWN
        }
        val technical = if (message.isEmpty()) className else "$className: $message"
        return RepairFailureReason(kind, technical)
    }

    /** The HTTP code the message blames, preferring the explicit «HTTP error 404» form. */
    private fun httpCode(message: String): Int? {
        HTTP_CODE.find(message)?.groupValues?.get(1)?.toIntOrNull()?.let { return it }
        return BARE_HTTP_CODE.find(message)?.value?.toIntOrNull()
    }

    /** The codes that mean the LINK itself died (the entry was removed or moved). */
    private val LINK_DOWN_CODES = setOf(404, 410)
}

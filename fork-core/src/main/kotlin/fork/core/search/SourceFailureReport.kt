package fork.core.search

/**
 * Why a source did not answer during a real search, classified for the
 * unresponsive-sources report. The classes are the owner's failure model
 * (2026-12-17): each one points at a different layer — the crowd, the site's
 * quota, the domain, the extension — so the report can be contrasted against
 * the source probe's calm verdicts and repeated classes can earn the engine
 * a protocol. Finer than [fork.core.repair.RepairFailureKind] on purpose:
 * a 429 is a quota, not a generic HTTP error, and a parse failure means the
 * site answered something the extension could not read.
 */
enum class SourceFailureKind {
    /** Timeout or WebView wait: healthy alone, drowned by the search's crowd. */
    AHOGO,

    /** The anti-bot challenge or its bypass failed. */
    CLOUDFLARE,

    /** HTTP 429: the site's quota/rate limit — transient by definition. */
    CUOTA,

    /** Any other HTTP error (403, 404, 5xx…). */
    HTTP,

    /** The domain does not resolve, the TLS handshake fails, or the site refuses the connection. */
    CONEXION,

    /** The site answered something the extension could not parse. */
    ILEGIBLE,

    /** Nothing in the class name or message identifies the failure. */
    DESCONOCIDA,
}

/** One classified failure: its kind plus the raw technical text, kept verbatim for the report. */
data class SourceFailure(
    val kind: SourceFailureKind,
    val technicalMessage: String,
)

/**
 * Classifies a search failure from its class name and message — the search
 * layer only holds a [Throwable], and fork-core stays Android-free, so like
 * [SearchRescuePolicy] this reads strings. First match wins:
 *  1. HTTP 429 in the message — CUOTA (before the generic HTTP rule).
 *  2. Cloudflare — the same signal [SearchRescuePolicy] rescues by.
 *  3. Timeout class/message or the WebView wait expiring — AHOGO.
 *  4. Any other HTTP code in the message — HTTP.
 *  5. DNS/TLS/connection class names and hints — CONEXION.
 *  6. Parser/serialization class names and hints — ILEGIBLE.
 *  7. Anything else — DESCONOCIDA, with the technical message as the only clue.
 */
object SourceFailureClassifier {

    private val HTTP_CODE = Regex("""(?i)\bhttp(?:\s+error)?[^\d]{0,20}?((4\d\d)|(5\d\d))\b""")

    // A bare code counts only when it stands alone: in «Failed to connect to
    // host/203.0.113.7:443» the 443 is the port, not a status — reading it as
    // one classified a refused connection as an HTTP error (test sfr_5).
    private val BARE_HTTP_CODE = Regex("""(?i)(?<![\d.:/])(4\d\d|5\d\d)(?![\d.:])""")

    private val TIMEOUT_HINTS = listOf("timeout", "timed out")
    private val CONNECTION_HINTS = listOf(
        "unable to resolve",
        "no address associated",
        "failed to connect",
        "connection refused",
        "no connection",
    )
    private val PARSE_CLASS_HINTS = listOf("Parse", "Serializ", "Json")
    private val PARSE_MESSAGE_HINTS = listOf("no value for", "expected begin", "parse error")

    fun classify(errorClassName: String, errorMessage: String?): SourceFailure {
        val message = errorMessage?.trim().orEmpty()
        val code = httpCode(message)
        val kind = when {
            code == 429 -> SourceFailureKind.CUOTA
            SearchRescuePolicy.isCloudflareFailure(errorClassName, message) -> SourceFailureKind.CLOUDFLARE
            errorClassName.endsWith("SocketTimeoutException") ||
                errorClassName.contains("Timeout", ignoreCase = true) ||
                TIMEOUT_HINTS.any { message.contains(it, ignoreCase = true) } ||
                message.contains("waiting for WebView", ignoreCase = true)
            -> SourceFailureKind.AHOGO

            code != null -> SourceFailureKind.HTTP
            errorClassName.endsWith("UnknownHostException") ||
                errorClassName.contains("SSL", ignoreCase = true) ||
                errorClassName.contains("Certificate", ignoreCase = true) ||
                CONNECTION_HINTS.any { message.contains(it, ignoreCase = true) }
            -> SourceFailureKind.CONEXION

            PARSE_CLASS_HINTS.any { errorClassName.contains(it, ignoreCase = true) } ||
                PARSE_MESSAGE_HINTS.any { message.contains(it, ignoreCase = true) }
            -> SourceFailureKind.ILEGIBLE

            else -> SourceFailureKind.DESCONOCIDA
        }
        val simpleName = errorClassName.substringAfterLast('.')
        val technical = if (message.isEmpty()) simpleName else "$simpleName: $message"
        return SourceFailure(kind, technical)
    }

    /** The HTTP code the message blames, preferring the explicit «HTTP error 404» form. */
    private fun httpCode(message: String): Int? {
        HTTP_CODE.find(message)?.groupValues?.get(1)?.toIntOrNull()?.let { return it }
        return BARE_HTTP_CODE.find(message)?.value?.toIntOrNull()
    }
}

/** Failed-attempt time of one failure kind: how many measured failed attempts, and their summed wall time. */
data class FailureTimeStat(
    val failedAttempts: Int,
    val totalMillis: Long,
)

/**
 * Thread-safe builder of a [FailureTimeStat]: the app layer records measured
 * failed attempts from concurrent searches and snapshots the totals for the
 * report. Negative times are clamped — a clock hiccup must not subtract.
 */
class FailureTimeAccumulator {
    private val attempts = java.util.concurrent.atomic.AtomicInteger(0)
    private val millis = java.util.concurrent.atomic.AtomicLong(0)

    fun add(elapsedMs: Long) {
        attempts.incrementAndGet()
        millis.addAndGet(elapsedMs.coerceAtLeast(0))
    }

    fun snapshot(): FailureTimeStat = FailureTimeStat(attempts.get(), millis.get())
}

/** One source that did not answer by the end of a run, with its final failure and its attempts. */
data class UnresponsiveSource(
    val sourceName: String,
    val failure: SourceFailure,
    /** Attempts made at the source (queries in bulk migration, tries in the single/global search). */
    val attempts: Int,
    /** Of those, how many failed. Equals [attempts] for a source that never answered. */
    val failedAttempts: Int,
)

/**
 * Everything [UnresponsiveSourcesReport] renders, counted without ambiguity:
 * a source counts as «no respondió» only when EVERY attempt made at it during
 * the run failed — one single answer, even an empty one, counts as responding.
 * [rescuedInCalmPass] is null for a flow with no calm second pass (bulk
 * migration): there «al final» means when the search's crowd finished.
 * [lostTimeByKind] is the run's measured cost of failing, per kind (the
 * owner's commission of 2026-12-21, to price a skip-the-dead protocol before
 * building one): only failed attempts whose wall time was measured count —
 * an attempt that answered never counts, and a failure that escaped the
 * engine counts as an attempt in its source's line but carries no time.
 */
data class UnresponsiveSourcesData(
    /** «migrar uno», «búsqueda global» or «migrar varios». */
    val flowLabel: String,
    /** The searched title or text; for bulk migration, the run's size. */
    val queryLabel: String,
    val generatedAt: String,
    val consulted: Int,
    val responded: Int,
    val rescuedInCalmPass: Int?,
    val unresponsive: List<UnresponsiveSource>,
    val lostTimeByKind: Map<SourceFailureKind, FailureTimeStat> = emptyMap(),
)

/**
 * The shareable plain-text report of the sources that did not answer in one
 * real search run — the counterpart of the probe's calm report, built so the
 * two can be contrasted source by source. Pure text building (ADR-001): the
 * app collects the outcomes and passes the counts in.
 */
object UnresponsiveSourcesReport {

    fun render(data: UnresponsiveSourcesData): String = buildString {
        appendLine("MihonFix — fuentes que no respondieron (${data.flowLabel})")
        appendLine("Fecha: ${data.generatedAt}")
        appendLine("Búsqueda: ${data.queryLabel}")
        appendLine(
            "Fuentes consultadas: ${data.consulted} · Respondieron: ${data.responded} · " +
                "No respondieron al final: ${data.unresponsive.size}",
        )
        data.rescuedInCalmPass?.let { rescued ->
            appendLine("Rescatadas en la segunda pasada tranquila: $rescued")
        }
        appendLine()
        appendLine(
            "Cómo se cuenta: una fuente figura como «no respondió» solo si fallaron TODAS las " +
                "consultas que se le hicieron en la corrida; si respondió aunque sea una vez " +
                "(aunque sin resultados), contó como que respondió.",
        )
        if (data.rescuedInCalmPass == null) {
            appendLine(
                "Este flujo no tiene segunda pasada tranquila: «al final» es al terminar la oleada de la búsqueda.",
            )
        }
        if (data.lostTimeByKind.isNotEmpty()) {
            appendLine()
            appendLine(
                "Tiempo perdido por tipo de fallo (solo intentos fallidos con tiempo medido: " +
                    "cada uno suma su tiempo de pared — su búsqueda y su puntuación — y se " +
                    "clasifica por el error que lo cerró; los intentos que respondieron no cuentan):",
            )
            val sorted = data.lostTimeByKind.entries.sortedWith(
                compareByDescending<Map.Entry<SourceFailureKind, FailureTimeStat>> { it.value.totalMillis }
                    .thenBy { it.key.ordinal },
            )
            for ((kind, stat) in sorted) {
                appendLine(
                    "■ ${kindLabel(kind)}: ${stat.failedAttempts} intentos · " +
                        formatDuration(stat.totalMillis),
                )
            }
            val totalMillis = data.lostTimeByKind.values.sumOf { it.totalMillis }
            appendLine("Total perdido en intentos fallidos: ${formatDuration(totalMillis)}")
        }
        if (data.unresponsive.isEmpty()) {
            appendLine()
            appendLine("Todas las fuentes respondieron.")
            return@buildString
        }
        for (source in data.unresponsive) {
            appendLine()
            appendLine("■ ${source.sourceName} — ${kindLabel(source.failure.kind)}")
            appendLine("  Error: ${source.failure.technicalMessage}")
            appendLine("  Intentos: ${source.failedAttempts} de ${source.attempts} fallaron")
        }
    }

    /** Duration in words: «≈ 0,4 s», «≈ 42 s», «≈ 4 min 31 s» or «≈ 1 h 05 min», by size. */
    private fun formatDuration(totalMillis: Long): String {
        val totalSeconds = totalMillis / 1000.0
        return when {
            totalSeconds < 10 -> {
                val tenths = kotlin.math.round(totalSeconds * 10).toInt()
                "≈ ${tenths / 10},${tenths % 10} s"
            }
            totalSeconds < 60 -> "≈ ${kotlin.math.round(totalSeconds).toInt()} s"
            totalSeconds < 3600 -> {
                val whole = totalSeconds.toInt()
                "≈ ${whole / 60} min ${(whole % 60).toString().padStart(2, '0')} s"
            }
            else -> {
                val wholeMinutes = (totalSeconds / 60).toInt()
                "≈ ${wholeMinutes / 60} h ${(wholeMinutes % 60).toString().padStart(2, '0')} min"
            }
        }
    }

    private fun kindLabel(kind: SourceFailureKind): String = when (kind) {
        SourceFailureKind.AHOGO -> "ahogo (timeout o espera bajo la oleada)"
        SourceFailureKind.CLOUDFLARE -> "Cloudflare"
        SourceFailureKind.CUOTA -> "cuota excedida (HTTP 429)"
        SourceFailureKind.HTTP -> "error HTTP"
        SourceFailureKind.CONEXION -> "DNS/conexión (el dominio no resuelve o no acepta conexión)"
        SourceFailureKind.ILEGIBLE -> "respuesta ilegible (parseo)"
        SourceFailureKind.DESCONOCIDA -> "error desconocido"
    }
}

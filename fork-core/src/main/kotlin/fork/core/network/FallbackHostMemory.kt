package fork.core.network

/**
 * Memoria por host del respaldo WebView (decisión del presidente, 2026-12-31):
 * «que ataquen cada error no tiene sentido a menos que recuerden los errores
 * y en la segunda vuelta se los salten».
 *
 * Cada host guarda un veredicto con vencimiento:
 *  - [FallbackHostVerdict.WALL_KNOWN]: un intento ya entregó por este host —
 *    su muro es real y el navegador lo atraviesa. Mientras vive el veredicto,
 *    los fallos dudosos de este host disparan sin pasar por la duda.
 *  - [FallbackHostVerdict.NO_RESCUE]: un intento ante un fallo dudoso ya se
 *    pagó y no entregó. Mientras vive el veredicto, los fallos dudosos de
 *    este host NO disparan: fallan rápido con su error real. (Los muros
 *    claros siguen disparando: su carril es otro, [FallbackFailureClass.WALL],
 *    y manda el enfriamiento corto de siempre.)
 *
 * Un fallo de muro que no entrega NO marca «no rescatar»: el muro sigue ahí y
 * la próxima vuelta merece su intento (el enfriamiento de 10 min acota el
 * ritmo). Un éxito pisa cualquier veredicto anterior.
 *
 * La ventana es de 7 días: las fuentes del presidente se mudan, caen y
 * reviven; una vez por semana el sistema se permite una nueva oportunidad
 * por host, no en cada pasada. La memoria se serializa a texto (una línea
 * por host) y la puerta de persistencia vive en el cableado: sin puerta, la
 * memoria dura lo que el proceso — el mismo arreglo que el registro del
 * motor recibió el 2026-12-18, porque el gesto normal del presidente es
 * correr una búsqueda, cerrar la app y compartir el registro después.
 *
 * Pura y con reloj inyectado (ADR-001): testeable en JVM.
 */
enum class FallbackHostVerdict {
    WALL_KNOWN,
    NO_RESCUE,
}

class FallbackHostMemory(
    private val clock: () -> Long = System::currentTimeMillis,
    private val maxEntries: Int = MAX_ENTRIES,
) {

    private data class Entry(
        val verdict: FallbackHostVerdict,
        val untilMs: Long,
        val reason: String,
    )

    private val entries = LinkedHashMap<String, Entry>()

    /** The host's live verdict, or null when none exists or it expired. */
    @Synchronized
    fun activeVerdict(host: String): FallbackHostVerdict? {
        val entry = entries[host] ?: return null
        if (clock() > entry.untilMs) {
            entries.remove(host)
            return null
        }
        return entry.verdict
    }

    /**
     * Whether a [FallbackFailureClass.DOUBTFUL] failure of [host] may pay its
     * one WebView attempt now: only an active NO_RESCUE verdict turns it away.
     */
    @Synchronized
    fun allowsDoubtfulAttempt(host: String): Boolean =
        activeVerdict(host) != FallbackHostVerdict.NO_RESCUE

    /**
     * Records how one paid attempt ended. [success] is the delivery policy's
     * success (the substitute replaced the original as a real success), not
     * mere delivery.
     */
    @Synchronized
    fun recordOutcome(host: String, failureClass: FallbackFailureClass, success: Boolean) {
        when {
            success -> put(host, FallbackHostVerdict.WALL_KNOWN, "attempt-delivered")
            failureClass == FallbackFailureClass.DOUBTFUL &&
                activeVerdict(host) != FallbackHostVerdict.WALL_KNOWN ->
                put(host, FallbackHostVerdict.NO_RESCUE, "doubtful-attempt-failed")
            else -> Unit
        }
    }

    private fun put(host: String, verdict: FallbackHostVerdict, reason: String) {
        entries.remove(host)
        entries[host] = Entry(verdict, clock() + VERDICT_WINDOW_MS, reason)
        while (entries.size > maxEntries) {
            entries.remove(entries.keys.first())
        }
    }

    /**
     * Serializes the live verdicts, one line per host:
     * `host<TAB>VERDICT<TAB>untilMs<TAB>reason`, under a format header.
     * Expired entries are dropped on the way out.
     */
    @Synchronized
    fun serialize(): String {
        val now = clock()
        val live = entries.filterValues { now <= it.untilMs }
        entries.clear()
        entries.putAll(live)
        val out = StringBuilder(HEADER)
        for ((host, entry) in live) {
            out.append('\n')
            out.append(host).append('\t')
            out.append(entry.verdict.name).append('\t')
            out.append(entry.untilMs).append('\t')
            out.append(entry.reason.replace('\t', ' ').replace('\n', ' '))
        }
        return out.toString()
    }

    /**
     * Loads what [serialize] wrote. Tolerant by design (diagnostic-grade
     * data): a foreign header voids the whole input, bad lines are skipped,
     * expired verdicts are dropped — a corrupt memory reads as «no memory»,
     * never as wrong verdicts.
     */
    @Synchronized
    fun load(serialized: String?) {
        entries.clear()
        if (serialized.isNullOrBlank()) return
        val lines = serialized.split('\n')
        if (lines.first().trim() != HEADER) return
        val now = clock()
        for (line in lines.drop(1)) {
            val parts = line.split('\t')
            if (parts.size < 3) continue
            val verdict = runCatching { FallbackHostVerdict.valueOf(parts[1]) }.getOrNull() ?: continue
            val untilMs = parts[2].toLongOrNull() ?: continue
            if (now > untilMs) continue
            val reason = parts.getOrNull(3).orEmpty()
            entries[parts[0]] = Entry(verdict, untilMs, reason)
            if (entries.size >= maxEntries) break
        }
    }

    companion object {
        /** One paid exploration per host per week; sources revive and move. */
        const val VERDICT_WINDOW_MS: Long = 7L * 24 * 60 * 60 * 1000

        /** Same per-host cap as the engine's other registries. */
        const val MAX_ENTRIES: Int = 128

        private const val HEADER = "FBHM1"
    }
}

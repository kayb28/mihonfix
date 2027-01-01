package fork.core.search

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Medición de fases por fuente (orden del presidente, 2026-12-31): la
 * búsqueda de migrar uno sigue lenta tras acotar el paralelismo (3), el
 * deadline (20 s) y el disparo del respaldo, y la sospecha de gerencia es la
 * fase de fichas — cada candidato indeciso (título distinto, sin descripción
 * en el resultado) paga una ficha, y las fuentes «inundadoras» producen esos
 * indecisos por decenas. Antes de corregir otra vez a ciegas, se mide.
 *
 * La disciplina es la del registro del motor (2026-12-18), porque el gesto
 * normal del presidente es cortar la corrida que no termina: cada fuente
 * deja su marca de APERTURA al empezar y su línea de CIERRE al terminar, y
 * ambas se persisten en el acto (la puerta de persistencia es del cableado).
 * Una corrida cortada a la mitad deja medidas todas las fuentes cerradas y
 * nombrada la que quedó abierta — la clavada — sin necesitar que la corrida
 * complete. Registrar solamente: nada de esto alimenta una decisión.
 *
 * El informe separa, por fuente: tiempo total, tiempo de fichas (con el
 * conteo de fichas traídas y de indecisos presentados) y el resto, que es la
 * búsqueda misma. El cierre suma además las peticiones de búsqueda que la
 * fuente pagó en su pasada (el contador A-21 de la capa de búsqueda: cada
 * fetchSearchPage es una petición — título, ancla, raw y reintentos), para
 * separar «muchas peticiones» de «una petición clavada»: la primera lectura
 * (corrida del 2026-12-31 21:09) dejó todo el tiempo en el cajón «búsqueda»
 * sin distinguirlas. Puro y testeable en JVM (ADR-001).
 */
data class SourcePhaseTiming(
    val id: Long,
    val sourceName: String,
    val startedAtMs: Long,
    /** Null mientras la fuente no cierra: en curso o clavada. */
    val totalMs: Long?,
    val fichaMs: Long,
    val fichaCount: Int,
    val presentedCount: Int,
    /** «ok» o el nombre simple del error final; vacío mientras está abierta. */
    val outcome: String,
    val calmRetry: Boolean,
    /** Peticiones de búsqueda (fetchSearchPage) que la pasada pagó; se fija al cierre. */
    val searchRequests: Int = 0,
)

class SourcePhaseTimingLog(
    private val maxEntries: Int = MAX_ENTRIES,
) {

    private sealed interface Entry {
        data class RunStart(val atMs: Long) : Entry
        data class Timing(val timing: SourcePhaseTiming) : Entry
    }

    private val entries = mutableListOf<Entry>()
    private var nextId = 1L

    /** Marks the start of a new run; the report only reads the last segment. */
    @Synchronized
    fun markRunStart(atMs: Long) {
        entries += Entry.RunStart(atMs)
        trim()
    }

    /** Opens a source's record and returns its id; persist right after. */
    @Synchronized
    fun open(sourceName: String, startedAtMs: Long, calmRetry: Boolean): Long {
        val id = nextId++
        entries += Entry.Timing(
            SourcePhaseTiming(
                id = id,
                sourceName = sourceName,
                startedAtMs = startedAtMs,
                totalMs = null,
                fichaMs = 0L,
                fichaCount = 0,
                presentedCount = 0,
                outcome = "",
                calmRetry = calmRetry,
            ),
        )
        trim()
        return id
    }

    /** Accumulates one ficha batch into an open record (the fetch funnel's report). */
    @Synchronized
    fun recordFichas(id: Long, elapsedMs: Long, fetchedCount: Int, presentedCount: Int) {
        val index = entries.indexOfFirst { it is Entry.Timing && it.timing.id == id }
        if (index < 0) return
        val timing = (entries[index] as Entry.Timing).timing
        if (timing.totalMs != null) return
        entries[index] = Entry.Timing(
            timing.copy(
                fichaMs = timing.fichaMs + elapsedMs,
                fichaCount = timing.fichaCount + fetchedCount,
                presentedCount = timing.presentedCount + presentedCount,
            ),
        )
    }

    /** Closes a source's record with its total time, final outcome and search requests paid. */
    @Synchronized
    fun close(id: Long, totalMs: Long, outcome: String, searchRequests: Int = 0) {
        val index = entries.indexOfFirst { it is Entry.Timing && it.timing.id == id }
        if (index < 0) return
        val timing = (entries[index] as Entry.Timing).timing
        entries[index] = Entry.Timing(
            timing.copy(totalMs = totalMs, outcome = outcome, searchRequests = searchRequests),
        )
    }

    private fun trim() {
        while (entries.size > maxEntries) entries.removeAt(0)
    }

    /**
     * The last run WITH records, in the order they opened. A newer run that
     * was started and cut before any source closed leaves an empty segment
     * and must not hide the measured one — the owner's recovery path after a
     * cut run is «share again», possibly after opening the flow once more.
     */
    @Synchronized
    fun lastRunTimings(): List<SourcePhaseTiming> = lastNonEmptySegment().second

    @Synchronized
    fun lastRunStartedAtMs(): Long? = lastNonEmptySegment().first

    private fun lastNonEmptySegment(): Pair<Long?, List<SourcePhaseTiming>> {
        var segmentStart: Long? = null
        var segment = mutableListOf<SourcePhaseTiming>()
        var bestStart: Long? = null
        var best: List<SourcePhaseTiming> = emptyList()
        for (entry in entries) {
            when (entry) {
                is Entry.RunStart -> {
                    if (segment.isNotEmpty()) {
                        best = segment
                        bestStart = segmentStart
                    }
                    segmentStart = entry.atMs
                    segment = mutableListOf()
                }
                is Entry.Timing -> segment += entry.timing
            }
        }
        if (segment.isNotEmpty()) {
            best = segment
            bestStart = segmentStart
        }
        return bestStart to best
    }

    /**
     * The shareable measurement section: open records first (the stuck
     * suspects), then closed ones by total time, with the run's search vs
     * fichas split in the header.
     */
    @Synchronized
    fun lastRunReport(): String {
        val timings = lastRunTimings()
        if (timings.isEmpty()) {
            return "Medición de fases por fuente: sin registros de migrar uno todavía."
        }
        val closed = timings.filter { it.totalMs != null }
        val open = timings.filter { it.totalMs == null }
        val searchMs = closed.sumOf { it.totalMs!! - it.fichaMs }
        val fichaMs = closed.sumOf { it.fichaMs }
        val fichaCount = closed.sumOf { it.fichaCount } + open.sumOf { it.fichaCount }
        val presented = closed.sumOf { it.presentedCount } + open.sumOf { it.presentedCount }
        val out = StringBuilder()
        out.append("Medición de fases por fuente — última corrida de migrar uno")
        lastRunStartedAtMs()?.let { out.append(" (inicio ").append(clockTime(it)).append(")") }
        out.append('\n')
        val searchRequests = closed.sumOf { it.searchRequests }
        out.append(
            "Cerradas: ${closed.size} · Sin cierre: ${open.size} · " +
                "Tiempo cerrado: búsqueda ${seconds(searchMs)} · fichas ${seconds(fichaMs)} " +
                "($fichaCount fichas de $presented indecisos presentados) · " +
                "peticiones de búsqueda $searchRequests",
        )
        val ordered = open.sortedBy { it.startedAtMs } +
            closed.sortedByDescending { it.totalMs }
        for (timing in ordered) {
            out.append('\n').append("- ").append(timing.sourceName).append(" — ")
            if (timing.totalMs == null) {
                out.append("SIN CIERRE desde ").append(clockTime(timing.startedAtMs))
                out.append(" · fichas hasta ahora ").append(seconds(timing.fichaMs))
                out.append(" (${timing.fichaCount}/${timing.presentedCount})")
            } else {
                out.append("total ").append(seconds(timing.totalMs))
                out.append(" · fichas ").append(seconds(timing.fichaMs))
                out.append(" (${timing.fichaCount}/${timing.presentedCount})")
                out.append(" · búsqueda ").append(seconds(timing.totalMs - timing.fichaMs))
                out.append(" · peticiones ").append(timing.searchRequests)
                out.append(" · ").append(timing.outcome.ifBlank { "ok" })
            }
            if (timing.calmRetry) out.append(" · reintento en calma")
        }
        return out.toString()
    }

    /**
     * Serializes the whole rolling log (run marks included), one line per
     * entry under a format header. Names and outcomes are tab-sanitized.
     */
    @Synchronized
    fun serialize(): String {
        val out = StringBuilder(HEADER)
        for (entry in entries) {
            out.append('\n')
            when (entry) {
                is Entry.RunStart -> out.append("R\t").append(entry.atMs)
                is Entry.Timing -> {
                    val t = entry.timing
                    out.append("T\t").append(t.id).append('\t')
                    out.append(clean(t.sourceName)).append('\t')
                    out.append(t.startedAtMs).append('\t')
                    out.append(t.totalMs ?: -1L).append('\t')
                    out.append(t.fichaMs).append('\t')
                    out.append(t.fichaCount).append('\t')
                    out.append(t.presentedCount).append('\t')
                    out.append(if (t.calmRetry) 1 else 0).append('\t')
                    out.append(clean(t.outcome)).append('\t')
                    out.append(t.searchRequests)
                }
            }
        }
        return out.toString()
    }

    /**
     * Loads what [serialize] wrote. Tolerant like every diagnostic record in
     * the fork: a foreign header voids the input, bad lines are skipped — a
     * corrupt log reads as «no measurement», never as wrong numbers.
     */
    @Synchronized
    fun load(serialized: String?) {
        entries.clear()
        nextId = 1L
        if (serialized.isNullOrBlank()) return
        val lines = serialized.split('\n')
        if (lines.first().trim() != HEADER) return
        for (line in lines.drop(1)) {
            val parts = line.split('\t')
            when (parts.firstOrNull()) {
                "R" -> parts.getOrNull(1)?.toLongOrNull()?.let { entries += Entry.RunStart(it) }
                "T" -> {
                    if (parts.size < 10) continue
                    val id = parts[1].toLongOrNull() ?: continue
                    val startedAt = parts[3].toLongOrNull() ?: continue
                    val total = parts[4].toLongOrNull() ?: continue
                    entries += Entry.Timing(
                        SourcePhaseTiming(
                            id = id,
                            sourceName = parts[2],
                            startedAtMs = startedAt,
                            totalMs = if (total < 0) null else total,
                            fichaMs = parts[5].toLongOrNull() ?: 0L,
                            fichaCount = parts[6].toIntOrNull() ?: 0,
                            presentedCount = parts[7].toIntOrNull() ?: 0,
                            outcome = parts[9],
                            calmRetry = parts[8] == "1",
                            searchRequests = parts.getOrNull(10)?.toIntOrNull() ?: 0,
                        ),
                    )
                    if (id >= nextId) nextId = id + 1
                }
            }
        }
        trim()
    }

    private fun clean(text: String): String = text.replace('\t', ' ').replace('\n', ' ')

    private fun seconds(ms: Long): String =
        String.format(Locale.US, "%.1f", ms / 1000.0).replace('.', ',') + " s"

    private fun clockTime(atMs: Long): String =
        SimpleDateFormat("HH:mm:ss", Locale.US).format(Date(atMs))

    companion object {
        /** Rolling cap: several runs of ~320 sources fit; the report reads the last one. */
        const val MAX_ENTRIES: Int = 1_200

        private const val HEADER = "SPT1"
    }
}

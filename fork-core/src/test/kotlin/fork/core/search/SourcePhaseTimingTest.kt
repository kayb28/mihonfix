package fork.core.search

import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import org.junit.jupiter.api.Test

/**
 * Medición de fases por fuente (2026-12-31): la corrida no necesita
 * completarse para medir — cada fuente abre y cierra su línea en el acto, y
 * la que nunca cierra queda nombrada como sospechosa de estar clavada.
 */
class SourcePhaseTimingTest {

    @Test
    fun `open, fichas and close land in the report with the phase split`() {
        val log = SourcePhaseTimingLog()
        log.markRunStart(1_000L)
        val flood = log.open("Inundadora", startedAtMs = 2_000L, calmRetry = false)
        log.recordFichas(flood, elapsedMs = 30_000L, fetchedCount = 20, presentedCount = 25)
        log.recordFichas(flood, elapsedMs = 11_000L, fetchedCount = 3, presentedCount = 3)
        log.close(flood, totalMs = 45_200L, outcome = "ok")
        val precise = log.open("Precisa", startedAtMs = 3_000L, calmRetry = false)
        log.close(precise, totalMs = 900L, outcome = "ok")

        val report = log.lastRunReport()
        report shouldContain "Cerradas: 2 · Sin cierre: 0"
        report shouldContain "fichas 41,0 s (23 fichas de 28 indecisos presentados)"
        report shouldContain "- Inundadora — total 45,2 s · fichas 41,0 s (23/28) · búsqueda 4,2 s · peticiones 0 · ok"
        report shouldContain "- Precisa — total 0,9 s · fichas 0,0 s (0/0) · búsqueda 0,9 s · peticiones 0 · ok"
        // The flood source sorts first: it owns the run's time.
        report.indexOf("Inundadora") shouldBe report.indexOf("- ") + 2
    }

    @Test
    fun `a source that never closes is named as the stuck suspect`() {
        val log = SourcePhaseTimingLog()
        log.markRunStart(1_000L)
        val stuck = log.open("Clavada", startedAtMs = 5_000L, calmRetry = false)
        log.recordFichas(stuck, elapsedMs = 18_000L, fetchedCount = 7, presentedCount = 25)
        val done = log.open("Sana", startedAtMs = 6_000L, calmRetry = false)
        log.close(done, totalMs = 2_000L, outcome = "ok")

        val report = log.lastRunReport()
        report shouldContain "Sin cierre: 1"
        report shouldContain "- Clavada — SIN CIERRE desde"
        report shouldContain "fichas hasta ahora 18,0 s (7/25)"
        // Open records lead the report.
        (report.indexOf("Clavada") < report.indexOf("Sana")) shouldBe true
    }

    @Test
    fun `the report only reads the last run segment`() {
        val log = SourcePhaseTimingLog()
        log.markRunStart(1_000L)
        val old = log.open("Vieja", startedAtMs = 2_000L, calmRetry = false)
        log.close(old, totalMs = 99_000L, outcome = "ok")
        log.markRunStart(200_000L)
        val fresh = log.open("Nueva", startedAtMs = 201_000L, calmRetry = true)
        log.close(fresh, totalMs = 1_000L, outcome = "TimeoutException")

        val report = log.lastRunReport()
        report shouldContain "Nueva"
        report.contains("Vieja") shouldBe false
        report shouldContain "reintento en calma"
        report shouldContain "TimeoutException"
        log.lastRunTimings().size shouldBe 1
    }

    @Test
    fun `records survive a serialize-load round trip, open ones included`() {
        val log = SourcePhaseTimingLog()
        log.markRunStart(1_000L)
        val a = log.open("Fuente A", startedAtMs = 2_000L, calmRetry = false)
        log.recordFichas(a, elapsedMs = 5_000L, fetchedCount = 4, presentedCount = 9)
        log.close(a, totalMs = 8_000L, outcome = "ok")
        log.open("Fuente B", startedAtMs = 3_000L, calmRetry = false)
        val saved = log.serialize()

        val restored = SourcePhaseTimingLog()
        restored.load(saved)
        restored.lastRunReport() shouldBe log.lastRunReport()
        restored.lastRunTimings().size shouldBe 2
        restored.lastRunTimings().first { it.sourceName == "Fuente B" }.totalMs shouldBe null

        // Foreign or corrupt input reads as no measurement.
        val corrupt = SourcePhaseTimingLog()
        corrupt.load("OTRA-COSA\nT\t1\tX\t0\t0\t0\t0\t0\t0\tok")
        corrupt.lastRunTimings().size shouldBe 0
        corrupt.load(null)
        corrupt.lastRunReport() shouldContain "sin registros"
    }

    @Test
    fun `a newer run cut before any source closed does not hide the measured one`() {
        val log = SourcePhaseTimingLog()
        log.markRunStart(1_000L)
        val measured = log.open("Medida", startedAtMs = 2_000L, calmRetry = false)
        log.close(measured, totalMs = 30_000L, outcome = "ok")
        // The owner reopens the flow and cuts the new run instantly: its
        // segment is empty and the report must still show the measured run.
        log.markRunStart(500_000L)

        val report = log.lastRunReport()
        report shouldContain "Medida"
        log.lastRunTimings().size shouldBe 1
        log.lastRunStartedAtMs() shouldBe 1_000L
    }

    @Test
    fun `search requests land in the report and survive serialization`() {
        val log = SourcePhaseTimingLog()
        log.markRunStart(1_000L)
        val id = log.open("Multiplicadora", startedAtMs = 2_000L, calmRetry = false)
        log.close(id, totalMs = 300_000L, outcome = "ok", searchRequests = 27)

        val report = log.lastRunReport()
        report shouldContain "peticiones de búsqueda 27"
        report shouldContain "· peticiones 27 · ok"

        val reloaded = SourcePhaseTimingLog()
        reloaded.load(log.serialize())
        reloaded.lastRunTimings().single().searchRequests shouldBe 27
    }

    @Test
    fun `records written before the requests field load with zero`() {
        val log = SourcePhaseTimingLog()
        log.load("SPT1\nR\t1000\nT\t1\tVieja\t2000\t5000\t0\t0\t0\t0\tok")
        log.lastRunTimings().single().searchRequests shouldBe 0
    }

    @Test
    fun `fichas recorded after close are refused`() {
        val log = SourcePhaseTimingLog()
        log.markRunStart(0L)
        val id = log.open("Sana", startedAtMs = 0L, calmRetry = false)
        log.close(id, totalMs = 1_000L, outcome = "ok")
        log.recordFichas(id, elapsedMs = 9_000L, fetchedCount = 9, presentedCount = 9)
        log.lastRunTimings().single().fichaMs shouldBe 0L
    }
}

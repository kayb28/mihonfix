package fork.core.search

import io.kotest.matchers.ints.shouldBeLessThan
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import org.junit.jupiter.api.Test

/**
 * Tests of the unresponsive-sources classification and report: the classes are
 * the owner's failure model (a 429 is a quota, never a generic HTTP error; a
 * timeout under the crowd is drowning, not death) and the rendered counts must
 * say exactly what was counted, so the report can be contrasted against the
 * probe's calm verdicts.
 */
class SourceFailureReportTest {

    @Test
    fun `sfr_1 a 429 is a quota, not a generic HTTP error`() {
        SourceFailureClassifier.classify("java.io.IOException", "HTTP error 429").kind shouldBe
            SourceFailureKind.CUOTA
        SourceFailureClassifier.classify("java.io.IOException", "429 Too Many Requests").kind shouldBe
            SourceFailureKind.CUOTA
    }

    @Test
    fun `sfr_2 cloudflare failures classify as cloudflare, before the timeout rule`() {
        SourceFailureClassifier.classify(
            "eu.kanade.tachiyomi.network.interceptor.CloudflareBypassException",
            null,
        ).kind shouldBe SourceFailureKind.CLOUDFLARE
        SourceFailureClassifier.classify(
            "java.io.IOException",
            "Fallo al evitar Cloudflare",
        ).kind shouldBe SourceFailureKind.CLOUDFLARE
    }

    @Test
    fun `sfr_3 timeouts and the WebView wait are drowning`() {
        SourceFailureClassifier.classify("java.net.SocketTimeoutException", "timeout").kind shouldBe
            SourceFailureKind.AHOGO
        SourceFailureClassifier.classify(
            "java.io.IOException",
            "Timed out waiting for WebView after 20s",
        ).kind shouldBe SourceFailureKind.AHOGO
    }

    @Test
    fun `sfr_4 other HTTP codes are HTTP errors`() {
        SourceFailureClassifier.classify("java.io.IOException", "HTTP error 404").kind shouldBe
            SourceFailureKind.HTTP
        SourceFailureClassifier.classify("java.io.IOException", "503 Service Unavailable").kind shouldBe
            SourceFailureKind.HTTP
    }

    @Test
    fun `sfr_5 DNS, TLS and refused connections are connection failures`() {
        SourceFailureClassifier.classify(
            "java.net.UnknownHostException",
            "Unable to resolve host \"scan.example\": No address associated with hostname",
        ).kind shouldBe SourceFailureKind.CONEXION
        SourceFailureClassifier.classify(
            "javax.net.ssl.SSLHandshakeException",
            "CertPathValidatorException: Trust anchor for certification path not found.",
        ).kind shouldBe SourceFailureKind.CONEXION
        SourceFailureClassifier.classify(
            "java.net.ConnectException",
            "Failed to connect to scan.example/203.0.113.7:443",
        ).kind shouldBe SourceFailureKind.CONEXION
    }

    @Test
    fun `sfr_6 parser failures are unreadable responses`() {
        SourceFailureClassifier.classify(
            "kotlinx.serialization.SerializationException",
            "Serializer for class 'ChapterList' is not found.",
        ).kind shouldBe SourceFailureKind.ILEGIBLE
        SourceFailureClassifier.classify(
            "java.lang.IllegalStateException",
            "No value for popularMangaRequest at 5",
        ).kind shouldBe SourceFailureKind.ILEGIBLE
    }

    @Test
    fun `sfr_7 anything else is unknown and keeps the raw message`() {
        val failure = SourceFailureClassifier.classify("java.lang.NullPointerException", "boom")
        failure.kind shouldBe SourceFailureKind.DESCONOCIDA
        failure.technicalMessage shouldBe "NullPointerException: boom"
        SourceFailureClassifier.classify("java.lang.NullPointerException", null)
            .technicalMessage shouldBe "NullPointerException"
    }

    @Test
    fun `sfr_8 the report states its counts and the counting rule`() {
        val text = UnresponsiveSourcesReport.render(
            UnresponsiveSourcesData(
                flowLabel = "migrar uno",
                queryLabel = "La Espada del Anormal",
                generatedAt = "2026-12-17 21:30",
                consulted = 210,
                responded = 207,
                rescuedInCalmPass = 2,
                unresponsive = listOf(
                    UnresponsiveSource(
                        sourceName = "Kumanga",
                        failure = SourceFailureClassifier.classify(
                            "java.io.IOException",
                            "HTTP error 429",
                        ),
                        attempts = 3,
                        failedAttempts = 3,
                    ),
                ),
            ),
        )
        text shouldContain "MihonFix — fuentes que no respondieron (migrar uno)"
        text shouldContain "Fuentes consultadas: 210 · Respondieron: 207 · No respondieron al final: 1"
        text shouldContain "Rescatadas en la segunda pasada tranquila: 2"
        text shouldContain "■ Kumanga — cuota excedida (HTTP 429)"
        text shouldContain "Error: IOException: HTTP error 429"
        text shouldContain "Intentos: 3 de 3 fallaron"
    }

    @Test
    fun `sfr_9 without a calm pass the report says so and omits the rescued count`() {
        val text = UnresponsiveSourcesReport.render(
            UnresponsiveSourcesData(
                flowLabel = "migrar varios",
                queryLabel = "corrida de 58 títulos",
                generatedAt = "2026-12-17 21:30",
                consulted = 210,
                responded = 210,
                rescuedInCalmPass = null,
                unresponsive = emptyList(),
            ),
        )
        text shouldContain "Este flujo no tiene segunda pasada tranquila"
        text shouldContain "Todas las fuentes respondieron."
        (text.contains("Rescatadas en la segunda pasada")) shouldBe false
    }

    @Test
    fun `sfr_10 lost time renders per kind, worst first, with its total`() {
        val text = UnresponsiveSourcesReport.render(
            UnresponsiveSourcesData(
                flowLabel = "migrar varios",
                queryLabel = "corrida de 58 títulos",
                generatedAt = "2026-12-21 20:00",
                consulted = 210,
                responded = 205,
                rescuedInCalmPass = null,
                unresponsive = emptyList(),
                lostTimeByKind = mapOf(
                    SourceFailureKind.CONEXION to FailureTimeStat(failedAttempts = 41, totalMillis = 38_000),
                    SourceFailureKind.AHOGO to FailureTimeStat(failedAttempts = 23, totalMillis = 271_000),
                ),
            ),
        )
        text shouldContain "Tiempo perdido por tipo de fallo"
        text shouldContain "■ ahogo (timeout o espera bajo la oleada): 23 intentos · ≈ 4 min 31 s"
        text shouldContain "■ DNS/conexión (el dominio no resuelve o no acepta conexión): 41 intentos · ≈ 38 s"
        text.indexOf("ahogo (timeout") shouldBeLessThan text.indexOf("DNS/conexión")
        text shouldContain "Total perdido en intentos fallidos: ≈ 5 min 09 s"
    }

    @Test
    fun `sfr_11 without lost time the report omits the block`() {
        val text = UnresponsiveSourcesReport.render(
            UnresponsiveSourcesData(
                flowLabel = "búsqueda global",
                queryLabel = "hola",
                generatedAt = "2026-12-21 20:00",
                consulted = 10,
                responded = 10,
                rescuedInCalmPass = 0,
                unresponsive = emptyList(),
            ),
        )
        (text.contains("Tiempo perdido")) shouldBe false
    }

    @Test
    fun `sfr_12 duration formats at the boundaries`() {
        fun rendered(millis: Long): String = UnresponsiveSourcesReport.render(
            UnresponsiveSourcesData(
                flowLabel = "migrar varios",
                queryLabel = "corrida de 1 título",
                generatedAt = "2026-12-21 20:00",
                consulted = 1,
                responded = 0,
                rescuedInCalmPass = null,
                unresponsive = emptyList(),
                lostTimeByKind = mapOf(
                    SourceFailureKind.HTTP to FailureTimeStat(failedAttempts = 1, totalMillis = millis),
                ),
            ),
        )
        rendered(400) shouldContain "≈ 0,4 s"
        rendered(42_000) shouldContain "≈ 42 s"
        rendered(271_000) shouldContain "≈ 4 min 31 s"
        rendered(3_900_000) shouldContain "≈ 1 h 05 min"
    }
}

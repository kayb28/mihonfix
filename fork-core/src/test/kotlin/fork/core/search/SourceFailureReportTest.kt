package fork.core.search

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
        // The generic timeouts of the 2026-12-25 run, pinned here on the
        // report side. The gate side pins the same pairs in srp_6, which
        // lands with PR #210 (not yet merged): once both are in, report
        // and gate cannot drift apart in silence.
        SourceFailureClassifier.classify("java.io.IOException", "timeout").kind shouldBe
            SourceFailureKind.AHOGO
        SourceFailureClassifier.classify("java.io.InterruptedIOException", "timeout").kind shouldBe
            SourceFailureKind.AHOGO
    }

    @Test
    fun `sfr_4 other HTTP codes are HTTP errors`() {
        SourceFailureClassifier.classify("java.io.IOException", "HTTP error 404").kind shouldBe
            SourceFailureKind.HTTP
        SourceFailureClassifier.classify("java.io.IOException", "503 Service Unavailable").kind shouldBe
            SourceFailureKind.HTTP
        SourceFailureClassifier.classify("java.io.IOException", "HTTP error 522").kind shouldBe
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
    fun `sfr_10 a bare number that names content is not an HTTP code`() {
        // A chapter number is content, not a status — and a bare 429 after a
        // word is not a quota either.
        SourceFailureClassifier.classify("java.io.IOException", "Chapter 404 not found").kind shouldBe
            SourceFailureKind.DESCONOCIDA
        SourceFailureClassifier.classify("java.io.IOException", "Chapter 429 not found").kind shouldBe
            SourceFailureKind.DESCONOCIDA
        // The number was stealing this from the parse rule, which is evaluated later.
        SourceFailureClassifier.classify(
            "java.lang.IllegalStateException",
            "No value for chapter 404",
        ).kind shouldBe SourceFailureKind.ILEGIBLE
        // Bare codes that do name a status keep classifying: at the start of the
        // message, or after punctuation rather than after a content word.
        SourceFailureClassifier.classify("java.io.IOException", "error code: 522").kind shouldBe
            SourceFailureKind.HTTP
        SourceFailureClassifier.classify(
            "java.io.IOException",
            "Unexpected status line: HTTP/1.1 404 Not Found",
        ).kind shouldBe SourceFailureKind.HTTP
    }

    @Test
    fun `sfr_11 a content word of any length before the number is still not a code`() {
        // FIX-REGEX-ICU-01: the word check left the regex (unbounded
        // look-behind crashes Android's ICU engine), so it must keep working
        // for words longer than any bound a regex could have declared.
        SourceFailureClassifier.classify(
            "java.io.IOException",
            "Supercalifragilisticexpialidociouschapter 404 not found",
        ).kind shouldBe SourceFailureKind.DESCONOCIDA
        SourceFailureClassifier.classify(
            "java.io.IOException",
            "Supercalifragilisticexpialidociouschapter 429 not found",
        ).kind shouldBe SourceFailureKind.DESCONOCIDA
    }
}

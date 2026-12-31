package fork.core.network

import fork.core.network.FallbackTriggerPolicy.classify
import fork.core.network.FallbackTriggerPolicy.errorKindOf
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

/**
 * Disparo del respaldo (2026-12-31): la clasificación del fallo decide si un
 * intento WebView se paga. Muros en el acto, dudosos una vez por ventana y
 * host (FallbackHostMemory), y lo que un navegador no puede rescatar falla
 * rápido. Evidencia: probador del 2026-12-31 (Ikigai muerta en la espera del
 * WebView con la directa sana; 522 de ~103–117 s; certificados de ~76 s).
 */
class FallbackTriggerPolicyTest {

    @Test
    fun `walls trigger at once`() {
        classify(403, FallbackErrorKind.NONE, challengePage = false) shouldBe FallbackFailureClass.WALL
        classify(429, FallbackErrorKind.NONE, challengePage = false) shouldBe FallbackFailureClass.WALL
        classify(200, FallbackErrorKind.NONE, challengePage = true) shouldBe FallbackFailureClass.WALL
        classify(null, FallbackErrorKind.OTHER, challengePage = true) shouldBe FallbackFailureClass.WALL
    }

    @Test
    fun `what a browser cannot rescue never triggers`() {
        for (code in listOf(520, 521, 522, 523, 524)) {
            classify(code, FallbackErrorKind.NONE, challengePage = false) shouldBe FallbackFailureClass.NEVER
        }
        classify(null, FallbackErrorKind.TIMEOUT, challengePage = false) shouldBe FallbackFailureClass.NEVER
        classify(null, FallbackErrorKind.TLS, challengePage = false) shouldBe FallbackFailureClass.NEVER
        classify(null, FallbackErrorKind.UNKNOWN_HOST, challengePage = false) shouldBe FallbackFailureClass.NEVER
        // Codes outside the historical trigger set stay out.
        for (code in listOf(200, 301, 400, 416, 418)) {
            classify(code, FallbackErrorKind.NONE, challengePage = false) shouldBe FallbackFailureClass.NEVER
        }
        classify(null, FallbackErrorKind.NONE, challengePage = false) shouldBe FallbackFailureClass.NEVER
    }

    @Test
    fun `the disguised-wall suspects are doubtful`() {
        // 401 (owner's 2026-12-16 door case), 404/410 (D-A soft-404 walls),
        // the rest of the deterministic 4xx and the non-origin 5xx.
        for (code in listOf(401, 404, 405, 406, 409, 410, 425, 500, 502, 503, 504, 500 + 99)) {
            classify(code, FallbackErrorKind.NONE, challengePage = false) shouldBe FallbackFailureClass.DOUBTFUL
        }
        classify(null, FallbackErrorKind.OTHER, challengePage = false) shouldBe FallbackFailureClass.DOUBTFUL
    }

    @Test
    fun `exception names map to error kinds`() {
        errorKindOf(null) shouldBe FallbackErrorKind.NONE
        errorKindOf("UnknownHostException") shouldBe FallbackErrorKind.UNKNOWN_HOST
        errorKindOf("SocketTimeoutException") shouldBe FallbackErrorKind.TIMEOUT
        errorKindOf("InterruptedIOException") shouldBe FallbackErrorKind.TIMEOUT
        errorKindOf("SSLHandshakeException") shouldBe FallbackErrorKind.TLS
        errorKindOf("SSLPeerUnverifiedException") shouldBe FallbackErrorKind.TLS
        errorKindOf("CertPathValidatorException") shouldBe FallbackErrorKind.TLS
        errorKindOf("CertificateException") shouldBe FallbackErrorKind.TLS
        errorKindOf("IOException") shouldBe FallbackErrorKind.OTHER
        errorKindOf("ConnectException") shouldBe FallbackErrorKind.OTHER
    }
}

package fork.core.repair

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

/**
 * Tests of the pure failure classification of the link repairer (fila «Reparador: mostrar
 * el MOTIVO del fallo»): the four kinds the design promised — 404/410 «enlace caído»,
 * other HTTP errors «fuente caída», timeout, sin conexión — plus the honest UNKNOWN for
 * everything else, keeping the technical message the report carries.
 */
class RepairFailureReasonPolicyTest {

    private fun kind(message: String, error: Throwable = IllegalStateException(message)) =
        RepairFailureReasonPolicy.classify(error).kind

    // ---------------------------------------------------- 404/410 → enlace caído

    @Test
    fun `rf_1 the fork HttpException form - HTTP error 404 - is LINK_DOWN`() {
        kind("HTTP error 404") shouldBe RepairFailureKind.LINK_DOWN
    }

    @Test
    fun `rf_1 HTTP error 410 is LINK_DOWN - the entry was removed`() {
        kind("HTTP error 410") shouldBe RepairFailureKind.LINK_DOWN
    }

    @Test
    fun `rf_1 a bare 404 Not Found message is LINK_DOWN`() {
        kind("404 Not Found") shouldBe RepairFailureKind.LINK_DOWN
    }

    // ---------------------------------------------------- 5xx / other 4xx → fuente caída

    @Test
    fun `rf_2 HTTP error 503 is SOURCE_DOWN`() {
        kind("HTTP error 503") shouldBe RepairFailureKind.SOURCE_DOWN
    }

    @Test
    fun `rf_2 HTTP error 500 is SOURCE_DOWN`() {
        kind("HTTP error 500") shouldBe RepairFailureKind.SOURCE_DOWN
    }

    @Test
    fun `rf_2 a 403 (site refusing, not a dead link) is SOURCE_DOWN`() {
        kind("HTTP error 403") shouldBe RepairFailureKind.SOURCE_DOWN
    }

    // ---------------------------------------------------- timeout

    @Test
    fun `rf_3 a SocketTimeoutException is TIMEOUT`() {
        val reason = RepairFailureReasonPolicy.classify(SocketTimeoutException("read timed out"))
        reason.kind shouldBe RepairFailureKind.TIMEOUT
    }

    @Test
    fun `rf_3 a timeout message is TIMEOUT`() {
        kind("connect timed out") shouldBe RepairFailureKind.TIMEOUT
    }

    // ---------------------------------------------------- sin conexión

    @Test
    fun `rf_4 an UnknownHostException is NO_CONNECTION`() {
        val reason = RepairFailureReasonPolicy.classify(UnknownHostException("Unable to resolve host"))
        reason.kind shouldBe RepairFailureKind.NO_CONNECTION
    }

    @Test
    fun `rf_4 a ConnectException is NO_CONNECTION`() {
        val reason = RepairFailureReasonPolicy.classify(ConnectException("Failed to connect to example.com"))
        reason.kind shouldBe RepairFailureKind.NO_CONNECTION
    }

    @Test
    fun `rf_4 an unable-to-resolve message is NO_CONNECTION`() {
        kind("Unable to resolve host \"source.example\": No address associated with hostname") shouldBe
            RepairFailureKind.NO_CONNECTION
    }

    // ---------------------------------------------------- unknown y mensaje técnico

    @Test
    fun `rf_5 anything else is UNKNOWN, never a guess`() {
        kind("Unexpected character '<' (code 60)") shouldBe RepairFailureKind.UNKNOWN
    }

    @Test
    fun `rf_5 a null error (only the item-level verdict) is UNKNOWN`() {
        RepairFailureReasonPolicy.classify(null).kind shouldBe RepairFailureKind.UNKNOWN
        RepairFailureReasonPolicy.classify(null).technicalMessage shouldBe ""
    }

    @Test
    fun `rf_5 the technical message keeps exception class and message for the report`() {
        val reason = RepairFailureReasonPolicy.classify(IllegalStateException("HTTP error 503"))
        reason.technicalMessage shouldBe "IllegalStateException: HTTP error 503"
    }

    @Test
    fun `rf_5 a message-less exception keeps at least its class name`() {
        val reason = RepairFailureReasonPolicy.classify(IllegalStateException())
        reason.technicalMessage shouldBe "IllegalStateException"
    }
}

package fork.core.sources

import fork.core.repair.RepairFailureKind
import fork.core.repair.RepairFailureReason
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

/**
 * Tests of the pure probe verdicts (probador de estatus de fuentes): the search door
 * healthy at once, healthy only after retries (the attempts count is the data the web
 * engines adapt with), the false error (search door dead, direct door alive — the
 * owner's «falla desde migrar pero funciona directo» case) and the real takedown
 * (both doors dead, each keeping its own classified failure).
 */
class SourceProbePolicyTest {

    private val searchDown = RepairFailureReason(RepairFailureKind.SOURCE_DOWN, "HTTP error 503")
    private val directDown = RepairFailureReason(RepairFailureKind.TIMEOUT, "probe timeout")

    @Test
    fun `sp_1 search answering on the first attempt is OK_FIRST_TRY`() {
        val verdict = SourceProbePolicy.classify(
            searchOk = true,
            searchAttempts = 1,
            searchFailure = null,
            directOk = null,
            directFailure = null,
        )
        verdict.status shouldBe SourceProbeStatus.OK_FIRST_TRY
        verdict.searchAttempts shouldBe 1
        verdict.searchFailure shouldBe null
        verdict.directFailure shouldBe null
    }

    @Test
    fun `sp_2 search answering on a later attempt is OK_AFTER_RETRIES and keeps the count`() {
        val verdict = SourceProbePolicy.classify(
            searchOk = true,
            searchAttempts = 3,
            searchFailure = null,
            directOk = null,
            directFailure = null,
        )
        verdict.status shouldBe SourceProbeStatus.OK_AFTER_RETRIES
        verdict.searchAttempts shouldBe 3
    }

    @Test
    fun `sp_3 search dead but direct alive is FALSE_ERROR_BY_DOOR and keeps the search failure`() {
        val verdict = SourceProbePolicy.classify(
            searchOk = false,
            searchAttempts = SourceProbePolicy.SEARCH_ATTEMPTS,
            searchFailure = searchDown,
            directOk = true,
            directFailure = null,
        )
        verdict.status shouldBe SourceProbeStatus.FALSE_ERROR_BY_DOOR
        verdict.searchFailure shouldBe searchDown
        verdict.directFailure shouldBe null
    }

    @Test
    fun `sp_4 both doors dead is DOWN and keeps both failures`() {
        val verdict = SourceProbePolicy.classify(
            searchOk = false,
            searchAttempts = SourceProbePolicy.SEARCH_ATTEMPTS,
            searchFailure = searchDown,
            directOk = false,
            directFailure = directDown,
        )
        verdict.status shouldBe SourceProbeStatus.DOWN
        verdict.searchFailure shouldBe searchDown
        verdict.directFailure shouldBe directDown
    }

    @Test
    fun `sp_5 a successful search clears a stale search failure from the verdict`() {
        val verdict = SourceProbePolicy.classify(
            searchOk = true,
            searchAttempts = 2,
            searchFailure = searchDown,
            directOk = null,
            directFailure = null,
        )
        verdict.status shouldBe SourceProbeStatus.OK_AFTER_RETRIES
        verdict.searchFailure shouldBe null
    }
}

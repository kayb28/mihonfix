package fork.core.sources

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

/**
 * Tests of the probe's two-way sync of the disabled set: down disables, healthy
 * re-enables, a false error never flips anything, and unprobed sources are untouched.
 */
class SourceProbeApplyPolicyTest {

    @Test
    fun `spa_1 a down source gets disabled and a healthy disabled one comes back`() {
        val change = SourceProbeApplyPolicy.apply(
            currentDisabled = setOf("revivable", "still-dead"),
            results = mapOf(
                "fresh-dead" to SourceProbeStatus.DOWN,
                "revivable" to SourceProbeStatus.OK_FIRST_TRY,
                "still-dead" to SourceProbeStatus.DOWN,
            ),
        )
        change.newDisabled shouldBe setOf("fresh-dead", "still-dead")
        change.disabledNow shouldBe 1
        change.enabledNow shouldBe 1
    }

    @Test
    fun `spa_2 a false error never flips the state in either direction`() {
        val change = SourceProbeApplyPolicy.apply(
            currentDisabled = setOf("disabled-false"),
            results = mapOf(
                "disabled-false" to SourceProbeStatus.FALSE_ERROR_BY_DOOR,
                "enabled-false" to SourceProbeStatus.FALSE_ERROR_BY_DOOR,
            ),
        )
        change.newDisabled shouldBe setOf("disabled-false")
        change.disabledNow shouldBe 0
        change.enabledNow shouldBe 0
    }

    @Test
    fun `spa_3 ok after retries also re-enables and unprobed sources keep their state`() {
        val change = SourceProbeApplyPolicy.apply(
            currentDisabled = setOf("flaky", "never-probed"),
            results = mapOf("flaky" to SourceProbeStatus.OK_AFTER_RETRIES),
        )
        change.newDisabled shouldBe setOf("never-probed")
        change.enabledNow shouldBe 1
    }
}

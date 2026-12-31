package fork.core.source

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class HealthAndSanitizeTest {
    @Test fun `classification honest`() {
        HealthClassification.classify(429, false, false) shouldBe HealthClassification.Kind.NETWORK_ERROR
        HealthClassification.classify(451, false, false) shouldBe HealthClassification.Kind.SOURCE_ERROR
        HealthClassification.classify(null, true, false) shouldBe HealthClassification.Kind.SOURCE_ERROR
        HealthClassification.classify(403, false, false) shouldBe HealthClassification.Kind.NEEDS_VERIFICATION
    }

    @Test fun `prune caps and ages`() {
        val items = (1..10).map { it.toLong() }
        HealthClassification.prune(items, { it }, now = 10, cap = 3, maxAgeMs = 100) shouldBe listOf(10L, 9L, 8L)
    }

    @Test fun `cause cycle terminates`() {
        val a = RuntimeException("a")
        val b = RuntimeException("b", a)
        a.initCause(b)
        HealthClassification.causeChain(a).size shouldBe 2
    }

    @Test fun `prune negative age and corrupt timestamps`() {
        HealthClassification.prune(listOf(10L), { it }, now = 10, cap = 3, maxAgeMs = -5) shouldBe listOf(10L)
        HealthClassification.prune(listOf(Long.MIN_VALUE), { it }, now = 10, cap = 3, maxAgeMs = 100) shouldBe
            emptyList()
        HealthClassification.classify(999, false, false) shouldBe HealthClassification.Kind.SOURCE_ERROR
    }

    @Test fun `percent clamped`() {
        PreferenceSanitize.percent(250) shouldBe 100
        PreferenceSanitize.percent(-5) shouldBe 0
    }
}

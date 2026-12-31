package fork.core.network

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

/**
 * Memoria por host del respaldo (2026-12-31): un fallo dudoso se paga una vez
 * por ventana y host; el veredicto vence a los 7 días porque las fuentes
 * reviven y se mudan; un muro probado no se desaprende por un fallo dudoso.
 */
class FallbackHostMemoryTest {

    private class ControlledClock {
        var now = 1_000_000L
        fun tick(ms: Long) {
            now += ms
        }
    }

    private fun memory(clock: ControlledClock) = FallbackHostMemory(clock = { clock.now })

    @Test
    fun `a failed doubtful attempt closes the host for the window`() {
        val c = ControlledClock()
        val m = memory(c)
        m.allowsDoubtfulAttempt("dead.example") shouldBe true
        m.recordOutcome("dead.example", FallbackFailureClass.DOUBTFUL, success = false)
        m.allowsDoubtfulAttempt("dead.example") shouldBe false
        m.activeVerdict("dead.example") shouldBe FallbackHostVerdict.NO_RESCUE
        // Other hosts are untouched.
        m.allowsDoubtfulAttempt("other.example") shouldBe true
        // Still closed long after the 10-minute cooldown would have elapsed.
        c.tick(60L * 60_000L)
        m.allowsDoubtfulAttempt("dead.example") shouldBe false
        // The verdict expires with the window: one new chance per week.
        c.tick(FallbackHostMemory.VERDICT_WINDOW_MS)
        m.allowsDoubtfulAttempt("dead.example") shouldBe true
        m.activeVerdict("dead.example") shouldBe null
    }

    @Test
    fun `a failed wall attempt leaves no verdict`() {
        val c = ControlledClock()
        val m = memory(c)
        m.recordOutcome("wall.example", FallbackFailureClass.WALL, success = false)
        m.activeVerdict("wall.example") shouldBe null
        m.allowsDoubtfulAttempt("wall.example") shouldBe true
    }

    @Test
    fun `a delivered attempt marks the host wall-known and success overwrites no-rescue`() {
        val c = ControlledClock()
        val m = memory(c)
        m.recordOutcome("dead.example", FallbackFailureClass.DOUBTFUL, success = false)
        m.activeVerdict("dead.example") shouldBe FallbackHostVerdict.NO_RESCUE
        m.recordOutcome("dead.example", FallbackFailureClass.DOUBTFUL, success = true)
        m.activeVerdict("dead.example") shouldBe FallbackHostVerdict.WALL_KNOWN
        m.allowsDoubtfulAttempt("dead.example") shouldBe true
    }

    @Test
    fun `a wall-known host is not unlearned by a doubtful failure`() {
        val c = ControlledClock()
        val m = memory(c)
        m.recordOutcome("wall.example", FallbackFailureClass.WALL, success = true)
        m.recordOutcome("wall.example", FallbackFailureClass.DOUBTFUL, success = false)
        m.activeVerdict("wall.example") shouldBe FallbackHostVerdict.WALL_KNOWN
        m.allowsDoubtfulAttempt("wall.example") shouldBe true
    }

    @Test
    fun `verdicts survive a serialize-load round trip, expired and corrupt data do not`() {
        val c = ControlledClock()
        val m = memory(c)
        m.recordOutcome("dead.example", FallbackFailureClass.DOUBTFUL, success = false)
        m.recordOutcome("wall.example", FallbackFailureClass.WALL, success = true)
        val saved = m.serialize()

        val restored = memory(c)
        restored.load(saved)
        restored.activeVerdict("dead.example") shouldBe FallbackHostVerdict.NO_RESCUE
        restored.activeVerdict("wall.example") shouldBe FallbackHostVerdict.WALL_KNOWN

        // After the window, the same snapshot restores nothing.
        c.tick(FallbackHostMemory.VERDICT_WINDOW_MS + 1)
        val late = memory(c)
        late.load(saved)
        late.activeVerdict("dead.example") shouldBe null

        // Foreign or corrupt input reads as no memory, never as verdicts.
        val corrupt = memory(c)
        corrupt.load("NOT-THE-FORMAT\nhost.example\tNO_RESCUE\t9999999999999\tx")
        corrupt.activeVerdict("host.example") shouldBe null
        corrupt.load(null)
        corrupt.load("FBHM1\nbroken-line")
        corrupt.activeVerdict("host.example") shouldBe null
    }

    @Test
    fun `the registry is bounded and evicts the eldest verdict`() {
        val c = ControlledClock()
        val m = FallbackHostMemory(clock = { c.now }, maxEntries = 2)
        m.recordOutcome("a.example", FallbackFailureClass.DOUBTFUL, success = false)
        m.recordOutcome("b.example", FallbackFailureClass.DOUBTFUL, success = false)
        m.recordOutcome("c.example", FallbackFailureClass.DOUBTFUL, success = false)
        m.activeVerdict("a.example") shouldBe null
        m.activeVerdict("b.example") shouldBe FallbackHostVerdict.NO_RESCUE
        m.activeVerdict("c.example") shouldBe FallbackHostVerdict.NO_RESCUE
    }
}

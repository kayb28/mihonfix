package eu.kanade.tachiyomi.ui.reader.setting

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.random.Random

/**
 * JVM fuzz tests for the safe-degradation rules of [ReadingModePolicy] (fix D1).
 * Corrupt user-data-derived values must resolve to a safe degrade, never throw.
 */
class ReadingModePolicyTest {

    // --- resolveFlag: valid values pass through ---

    @Test
    fun `valid flags resolve to themselves`() {
        ReadingModePolicy.VALID_FLAGS.forEach { flag ->
            assertEquals(flag, ReadingModePolicy.resolveFlag(flag))
        }
    }

    @Test
    fun `null flag degrades to null instead of crashing`() {
        assertNull(ReadingModePolicy.resolveFlag(null))
    }

    @Test
    fun `flag zero (DEFAULT) is not a stored value and resolves to null`() {
        assertNull(ReadingModePolicy.resolveFlag(0))
    }

    @Test
    fun `masked-off garbage degrades to null`() {
        assertNull(ReadingModePolicy.resolveFlag(0x00000001 or 0x10), "17 is not a valid flag")
    }

    // --- resolveFlag: JVM fuzz over hostile values ---

    @Test
    fun `fuzz hostile values never throw and never validate garbage`() {
        val hostile = listOf(
            -1, -2, Int.MIN_VALUE, Int.MAX_VALUE, Int.MAX_VALUE - 1, 6, 7, 8,
            0x00000007 + 1, -0x00000001, 100, 255, 1 shl 30,
        )
        hostile.forEach { value ->
            val resolved = ReadingModePolicy.resolveFlag(value)
            if (value in ReadingModePolicy.VALID_FLAGS) {
                assertEquals(value, resolved)
            } else {
                assertNull(resolved, "value $value must not validate")
            }
        }
    }

    @Test
    fun `fuzz random values never throw`() {
        val rng = Random(0x5EED)
        repeat(10_000) {
            val value = rng.nextInt()
            val resolved = ReadingModePolicy.resolveFlag(value)
            assertTrue(resolved == null || resolved in ReadingModePolicy.VALID_FLAGS)
        }
    }

    // --- dualPagerApplies (A11): only the stock horizontal pagers pair pages ---

    @Test
    fun `the dual pager applies to the horizontal navigation flags`() {
        assertTrue(ReadingModePolicy.dualPagerApplies(dualLayoutSelected = true, navigationFlag = 1), "LEFT_TO_RIGHT")
        assertTrue(ReadingModePolicy.dualPagerApplies(dualLayoutSelected = true, navigationFlag = 2), "RIGHT_TO_LEFT")
    }

    @Test
    fun `vertical and webtoon navigations never pair pages`() {
        listOf(3, 4, 5).forEach { flag ->
            assertEquals(
                false,
                ReadingModePolicy.dualPagerApplies(dualLayoutSelected = true, navigationFlag = flag),
                "flag $flag must stay single-page",
            )
        }
    }

    @Test
    fun `single layout and corrupt flags degrade to the single-page viewer`() {
        assertEquals(false, ReadingModePolicy.dualPagerApplies(dualLayoutSelected = false, navigationFlag = 1))
        assertEquals(false, ReadingModePolicy.dualPagerApplies(dualLayoutSelected = true, navigationFlag = null))
        assertEquals(false, ReadingModePolicy.dualPagerApplies(dualLayoutSelected = true, navigationFlag = 0))
        assertEquals(false, ReadingModePolicy.dualPagerApplies(dualLayoutSelected = true, navigationFlag = 99))
    }

    @Test
    fun `fuzz hostile flags never enable the dual pager`() {
        val rng = Random(0xA11)
        repeat(10_000) {
            val value = rng.nextInt()
            val applies = ReadingModePolicy.dualPagerApplies(dualLayoutSelected = true, navigationFlag = value)
            assertTrue(value !in listOf(1, 2) || applies, "flags 1/2 must apply")
            assertTrue(value in listOf(1, 2) || !applies, "any other flag must not apply")
        }
    }
}

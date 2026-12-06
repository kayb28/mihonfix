package eu.kanade.tachiyomi.ui.reader.loader

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

/**
 * P7 serie roja (evidence/p7-first-page-red — ORDEN CONSOLIDADA ÚNICA Prioridad 7,
 * ORDEN COMPLEMENTARIA §1): the initial chapter load plan contract — [V ancla]
 * HttpPageLoader.getPages starts the chapter as chunks of ONE page in series
 * (loadByRollingChunked(0, 1, 1), joinAll per chunk :201-206), so when the first
 * page IS the manhua cover (heavy, or needing its own image-url resolution) the
 * rest of the chapter waits behind it — «el HQ se queda cargando la 1 mientras la
 * 2 ya cargó». The contract: the initial plan rides the SAME rolling sizes the
 * viewer replans with on every page turn (3→5), never a series of 1-page chunks.
 */
class ChapterInitialLoadPolicyTest {

    @Test
    fun `the chapter starts with the viewer's rolling plan - 3 pages at once, rolling to 5`() {
        ChapterInitialLoadPolicy.initialChunkStartSize() shouldBe 3
        ChapterInitialLoadPolicy.initialChunkEndSize() shouldBe 5
    }

    @Test
    fun `the initial plan is never a 1-page series and never shrinks`() {
        val start = ChapterInitialLoadPolicy.initialChunkStartSize()
        val end = ChapterInitialLoadPolicy.initialChunkEndSize()
        (start >= 2) shouldBe true
        (end >= start) shouldBe true
    }
}

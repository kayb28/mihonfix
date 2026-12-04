package eu.kanade.tachiyomi.ui.reader.viewer.webgpu

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

/**
 * Regresiones visor R1 (orden 2026-12-02): tras el fix del Fallo F, una tira a
 * fit-ancho expande a un quad por tesela y el presupuesto compartido de 12 quads
 * del frame continuo truncaba en silencio -> bandas negras "entre paginas". La
 * seleccion es pura, JVM-testable: [ContinuousTileSelectionPolicy].
 */
class ContinuousTileSelectionPolicyTest {

    private fun quad(
        handle: Int,
        offsetX: Float,
        offsetY: Float,
        scaleX: Float,
        scaleY: Float,
    ) = ContinuousTileSelectionPolicy.TileQuad(handle, scaleX, scaleY, offsetX, offsetY)

    // R1: two 7-tile strips on screen - only the on-screen window of each intersects the
    // viewport; the frame draws JUST those, within the 16-quad budget (ENMIENDA v1 del
    // ciclo 5: 12->16). The pre-fix
    // selection returned the first 12 tiles in document order, so the second strip's
    // on-screen tile was truncated away and the background showed as a black band.
    @Test
    fun `R1 viewport-intersecting tiles are selected, off-viewport tiles are not`() {
        val stripA = (0..6).map { i -> quad(i, 0f, 31f - (i + 0.5f) * 4f, 1f, 2f) }
        val stripB = (0..6).map { i -> quad(100 + i, 0f, 3f - (i + 0.5f) * 4f, 1f, 2f) }
        val selected = ContinuousTileSelectionPolicy.selectTiles(listOf(stripA, stripB), maxQuads = 16)
        selected.size shouldBe 1
        selected.single().handle shouldBe 100
    }

    // R1: a frame whose viewport-intersecting tiles ALONE exceed the budget fails loud
    // (degraded session), never truncates in silence: silent truncation is what painted
    // the black bands between pages.
    @Test
    fun `R1 over-budget after culling fails loud instead of truncating`() {
        val onScreen = (0..16).map { i -> quad(i, 0f, 0f, 1f, 0.5f) }
        val threw = try {
            ContinuousTileSelectionPolicy.selectTiles(listOf(onScreen), maxQuads = 16)
            false
        } catch (e: ContinuousTileSelectionPolicy.OverBudgetException) {
            e.visibleQuads shouldBe 17
            e.budget shouldBe 16
            true
        }
        threw shouldBe true
    }

    // E3-style pin: single-tile pages (every normal page) on screen keep today's
    // one-quad-per-page drawing, in reading order.
    @Test
    fun `single-tile pages on screen are selected in order`() {
        val pages = listOf(
            listOf(quad(0, 0f, 0f, 1f, 1f)),
            listOf(quad(1, 0f, 0f, 1f, 1f)),
        )
        val selected = ContinuousTileSelectionPolicy.selectTiles(pages, maxQuads = 16)
        selected.map { it.handle } shouldBe listOf(0, 1)
    }

    // The pure geometry: a quad needs drawing iff its NDC rectangle intersects [-1,1]^2
    // (edge-sharing counts as intersecting: adjacent tiles share edges).
    @Test
    fun `intersectsViewport matches the NDC viewport rectangle`() {
        ContinuousTileSelectionPolicy.intersectsViewport(quad(0, 0f, 0f, 1f, 1f)) shouldBe true
        ContinuousTileSelectionPolicy.intersectsViewport(quad(1, 0f, 3f, 1f, 1f)) shouldBe false
        ContinuousTileSelectionPolicy.intersectsViewport(quad(2, 0f, -3f, 1f, 1f)) shouldBe false
        ContinuousTileSelectionPolicy.intersectsViewport(quad(3, 5f, 0f, 1f, 1f)) shouldBe false
        ContinuousTileSelectionPolicy.intersectsViewport(quad(4, 0f, 1f, 1f, 1f)) shouldBe true
        ContinuousTileSelectionPolicy.intersectsViewport(quad(5, 0f, 2f, 1f, 1f)) shouldBe false
    }

    // S1 ciclo 5 + ENMIENDA v1: the repro p2's region-route plan at the HQ effective
    // ceiling (4096) is 13 bands — at the pre-amendment budget of 12 the frame could not
    // hold them; the amended budget (PARAMS_SLOTS 16) holds the WHOLE page on screen at
    // once, so the paged and continuous routes agree on the same repro without truncation.
    @Test
    fun `the repro's 13 bands at the HQ ceiling fit the amended 16-quad budget`() {
        val ceiling = DeviceTextureLimitPolicy.regionBandCeiling(deviceLimit = 16384)
        val tiles = GpuTilePlanPolicy.planTiles(width = 800, height = 49740, maxDimension = ceiling)
        tiles.size shouldBe 13
        val pages = tiles.map { listOf(quad(it.hashCode(), 0f, 0f, 1f, 1f)) }
        val selected = ContinuousTileSelectionPolicy.selectTiles(pages, maxQuads = 16)
        selected.size shouldBe 13
    }
}

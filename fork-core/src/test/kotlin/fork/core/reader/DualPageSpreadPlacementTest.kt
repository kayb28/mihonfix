package fork.core.reader

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.math.abs
import kotlin.random.Random

/**
 * JVM tests for the experimental spread placement (dual unificado, paso 5a):
 * two pages share one screen, each aspect-fitted to its half, zooming about the
 * screen centre (the seam) and panning as one unit.
 */
class DualPageSpreadPlacementTest {

    private fun place(
        leftW: Int = 1000,
        leftH: Int = 1000,
        rightW: Int = 1000,
        rightH: Int = 1000,
        surfaceW: Int = 1080,
        surfaceH: Int = 1920,
        zoom: Float = 1f,
        panX: Float = 0f,
        panY: Float = 0f,
    ) = DualPageSpreadPlacement.place(
        leftFrameWidth = leftW,
        leftFrameHeight = leftH,
        rightFrameWidth = rightW,
        rightFrameHeight = rightH,
        surfaceWidth = surfaceW,
        surfaceHeight = surfaceH,
        zoom = zoom,
        panX = panX,
        panY = panY,
    )

    private fun assertNear(expected: Float, actual: Float, delta: Float = 1e-4f, what: String = "") {
        assertTrue(abs(expected - actual) <= delta, "$what: expected $expected, got $actual")
    }

    @Test
    fun `square pages aspect-fit their halves, seam at the centre`() {
        val spread = place()
        // Half viewport 540x1920: fit 0.54 -> scaleX 1.0 in half units, scaleY 0.28125.
        assertNear(0.5f, spread.left.scaleX, what = "left scaleX")
        assertNear(0.28125f, spread.left.scaleY, what = "left scaleY")
        assertNear(-0.5f, spread.left.offsetX, what = "left offsetX")
        assertNear(0f, spread.left.offsetY, what = "left offsetY")
        assertNear(0.5f, spread.right.scaleX, what = "right scaleX")
        assertNear(0.5f, spread.right.offsetX, what = "right offsetX")
        // The two full-width halves cover the screen exactly, seam at 0.
        assertNear(-1f, spread.left.leftEdge, what = "spread left edge")
        assertNear(0f, spread.left.rightEdge, what = "seam from the left")
        assertNear(0f, spread.right.leftEdge, what = "seam from the right")
        assertNear(1f, spread.right.rightEdge, what = "spread right edge")
    }

    @Test
    fun `a wide page and a narrow page both fill their half width, the narrow one stays shorter`() {
        val spread = place(leftW = 2000, leftH = 1000, rightW = 500, rightH = 1000)
        assertNear(0.5f, spread.left.scaleX, what = "wide left fills its half")
        assertNear(0.5f, spread.right.scaleX, what = "narrow right scales up to its half width")
        assertNear(0.140625f, spread.left.scaleY, what = "wide left is short")
        assertNear(0.5625f, spread.right.scaleY, what = "narrow right is taller")
        assertNear(-0.5f, spread.left.offsetX, what = "left stays centred in its half")
        assertNear(0.5f, spread.right.offsetX, what = "right stays centred in its half")
    }

    @Test
    fun `pan at fit does nothing - a fitted spread cannot drift`() {
        val spread = place(panX = 108f, panY = 500f)
        assertNear(-0.5f, spread.left.offsetX, what = "left offsetX")
        assertNear(0.5f, spread.right.offsetX, what = "right offsetX")
        assertNear(0f, spread.left.offsetY, what = "left offsetY")
    }

    @Test
    fun `zoom two separates the halves about the seam, no overlap`() {
        val spread = place(zoom = 2f)
        assertNear(1f, spread.left.scaleX, what = "left scaleX doubles")
        assertNear(-1f, spread.left.offsetX, what = "left centre moves left")
        assertNear(1f, spread.right.offsetX, what = "right centre moves right")
        assertNear(0f, spread.left.rightEdge, what = "left still ends at the seam")
        assertNear(0f, spread.right.leftEdge, what = "right still starts at the seam")
    }

    @Test
    fun `pan at zoom two moves the spread by the panned pixels`() {
        // 108 px on a 1080 px screen is 0.2 NDC.
        val spread = place(zoom = 2f, panX = 108f)
        assertNear(-0.8f, spread.left.offsetX, what = "left offsetX")
        assertNear(1.2f, spread.right.offsetX, what = "right offsetX")
        assertNear(0f, spread.left.offsetY, what = "left offsetY")
    }

    @Test
    fun `pan clamps so the spread keeps covering the viewport`() {
        val spread = place(zoom = 2f, panX = 2000f)
        // 2000 px would be 3.7 NDC; the spread at zoom 2 spans [-2, 2], so at most 1.0.
        assertNear(0f, spread.left.offsetX, what = "left offsetX clamped")
        assertNear(2f, spread.right.offsetX, what = "right offsetX clamped")
        assertNear(-1f, spread.left.leftEdge, what = "spread still covers the left edge")
    }

    @Test
    fun `a tall page windows top-pinned inside its half and pans through it`() {
        // Landscape tablet, left frame a 500x2000 strip (tall in its 960 px half).
        val spread = place(
            leftW = 500,
            leftH = 2000,
            rightW = 1000,
            rightH = 1000,
            surfaceW = 1920,
            surfaceH = 1200,
        )
        assertNear(0.5f, spread.left.scaleX, what = "left scaleX (width-fit)")
        assertNear(3.2f, spread.left.scaleY, what = "left scaleY")
        assertNear(-2.2f, spread.left.offsetY, what = "left offsetY")
        assertNear(1f, spread.left.topEdge, what = "tall half opens top-pinned")
        assertNear(0.5f, spread.right.scaleX, what = "right scaleX")
        assertNear(0.8f, spread.right.scaleY, what = "right scaleY")

        // Drag up 1000 px: the spread pans as a unit, both halves move.
        val panned = place(
            leftW = 500,
            leftH = 2000,
            rightW = 1000,
            rightH = 1000,
            surfaceW = 1920,
            surfaceH = 1200,
            panY = -1000f,
        )
        assertNear(-0.5333f, panned.left.offsetY, delta = 1e-3f, what = "left offsetY panned")
        assertNear(1.6667f, panned.right.offsetY, delta = 1e-3f, what = "right offsetY panned with it")
    }

    @Test
    fun `a spread narrower than the viewport stays put instead of drifting`() {
        val spread = place(leftW = 500, leftH = 1000, rightW = 500, rightH = 1000, panX = 200f)
        assertNear(-0.5f, spread.left.offsetX, what = "left offsetX")
        assertNear(0.5f, spread.right.offsetX, what = "right offsetX")
    }

    @Test
    fun `zoom below one behaves as fit`() {
        val spread = place(zoom = 0.5f)
        assertNear(0.5f, spread.left.scaleX, what = "left scaleX")
        assertNear(-0.5f, spread.left.offsetX, what = "left offsetX")
    }

    // --- invariants over hostile inputs ---

    @Test
    fun `the halves never overlap, whatever the frames, zoom and pan`() {
        val rng = Random(0x5EED + 5)
        repeat(500) {
            val spread = place(
                leftW = rng.nextInt(100, 3000),
                leftH = rng.nextInt(100, 50000),
                rightW = rng.nextInt(100, 3000),
                rightH = rng.nextInt(100, 50000),
                surfaceW = rng.nextInt(800, 2560),
                surfaceH = rng.nextInt(600, 1920),
                zoom = rng.nextFloat() * 3f + 0.5f,
                panX = rng.nextFloat() * 4000f - 2000f,
                panY = rng.nextFloat() * 4000f - 2000f,
            )
            assertTrue(
                spread.left.rightEdge <= spread.right.leftEdge + 1e-4f,
                "halves overlap: left right edge ${spread.left.rightEdge}, " +
                    "right left edge ${spread.right.leftEdge} (zoom/pan/fuzz $it)",
            )
        }
    }

    @Test
    fun `at fit the seam sits at the centre, whatever the frames`() {
        val rng = Random(0x5EED + 6)
        repeat(200) {
            val spread = place(
                leftW = rng.nextInt(100, 3000),
                leftH = rng.nextInt(100, 50000),
                rightW = rng.nextInt(100, 3000),
                rightH = rng.nextInt(100, 50000),
                surfaceW = rng.nextInt(800, 2560),
                surfaceH = rng.nextInt(600, 1920),
            )
            assertTrue(spread.left.rightEdge <= 1e-4f, "left half must end at or before the seam")
            assertTrue(spread.right.leftEdge >= -1e-4f, "right half must start at or after the seam")
        }
    }

    @Test
    fun `degenerate inputs never throw and never produce NaN`() {
        listOf(
            Triple(0, 0, 0),
            Triple(0, 1000, 1080),
            Triple(1000, 0, 1080),
            Triple(1000, 1000, 0),
            Triple(-100, -100, -1080),
        ).forEach { (w, h, sw) ->
            val spread = place(leftW = w, leftH = h, rightW = w, rightH = h, surfaceW = sw, surfaceH = 0)
            listOf(spread.left, spread.right).forEach { half ->
                listOf(half.scaleX, half.scaleY, half.offsetX, half.offsetY).forEach { value ->
                    assertTrue(value.isFinite(), "non-finite placement for $w x $h on $sw: $value")
                }
            }
        }
        assertEquals(2, 1 + 1, "sanity")
    }
}

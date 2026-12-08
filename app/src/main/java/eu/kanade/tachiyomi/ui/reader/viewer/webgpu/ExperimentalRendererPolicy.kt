package eu.kanade.tachiyomi.ui.reader.viewer.webgpu

/**
 * Backend selection for the EXPERIMENTAL viewer (orden del usuario 2026-12-08: «busca una
 * alternativa a webgpu y métela en ese visor — debe entregar la misma o mayor calidad que
 * WebGPU»): the EXPERIMENTAL renders through native OpenGL ES 3 (EGL window surface,
 * [GlesSurfaceRenderer]) and the androidx.webgpu (Dawn) renderer is retired from this path.
 *
 * Why GLES and not another WebGPU runtime: five fix cycles propped the alpha library up —
 * the per-start device churn that leaked GPU devices until the exit gestures froze (Fallo H,
 * upstream b/428866400), the spec-default texture ceiling that blacked tall pages (S1
 * c1-c5), and the multi-tile band draws that never landed on the user's device (RUTA B).
 * OpenGL ES 3.0 is guaranteed by the Android CDD from API 21 (the app's floor is 26) — there
 * is no runtime to probe-and-fall-off, no device pool to leak, and the tile-splitting,
 * region-decoding and double-floor policies the fix cycles built are backend-agnostic and
 * keep working bit-for-bit on top of it.
 *
 * The HQ viewer's ca.mpreg engine is NOT part of this axis (R10 — its own backend stays
 * untouched, still running what it ran).
 */
object ExperimentalRendererPolicy {

    /** The render backend an EXPERIMENTAL viewer may draw through. */
    enum class Renderer {
        /** Native OpenGL ES 3 (EGL window surface) — no WebGPU runtime involved. */
        GLES,

        /** androidx.webgpu (Dawn) — the retired alpha backend of the migration era. */
        ANDROIDX_WEBGPU,
    }

    /** The EXPERIMENTAL renders through the native GLES backend. */
    fun renderer(): Renderer = Renderer.GLES

    /**
     * True when the backend must pass its runtime probe before the viewer may stay up — the
     * fallback path (EXPERIMENTAL -> HQ for the session) stays armed behind it either way:
     * GLES is a CDD guarantee, but a broken driver or a headless context must still hand the
     * reader back instead of a black surface.
     */
    fun requiresRuntimeProbe(renderer: Renderer): Boolean = true
}

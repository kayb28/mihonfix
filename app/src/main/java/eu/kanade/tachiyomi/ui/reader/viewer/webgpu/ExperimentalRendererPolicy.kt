package eu.kanade.tachiyomi.ui.reader.viewer.webgpu

/**
 * SKELETON of the GLES backend order (serie roja evidence/gles-backend-red): the backend the
 * EXPERIMENTAL viewer renders through.
 *
 * Current behavior (fork.63, androidx.webgpu/Dawn): the EXPERIMENTAL viewer renders through the
 * androidx.webgpu renderer — the alpha library whose device churn leaked (Fallo H), whose
 * texture ceilings broke tall pages (S1 c1-c5) and whose multi-tile draws stayed black on the
 * user's device (RUTA B). This skeleton answers exactly what the fork does TODAY; the contract
 * tests of the serie roja demand the GLES answer and fail against it.
 */
object ExperimentalRendererPolicy {

    /** The render backend an EXPERIMENTAL viewer may draw through. */
    enum class Renderer {
        /** Native OpenGL ES 3 (EGL window surface) — no WebGPU runtime involved. */
        GLES,

        /** androidx.webgpu (Dawn) — the retired alpha backend of the migration era. */
        ANDROIDX_WEBGPU,
    }

    /** Today: the EXPERIMENTAL renders through androidx.webgpu. */
    fun renderer(): Renderer = Renderer.ANDROIDX_WEBGPU

    /**
     * True when the backend must pass its runtime probe before the viewer may stay up — the
     * fallback path (EXPERIMENTAL -> HQ for the session) stays armed behind it either way.
     */
    fun requiresRuntimeProbe(renderer: Renderer): Boolean = true
}

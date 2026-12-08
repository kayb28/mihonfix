package eu.kanade.tachiyomi.ui.reader.viewer.webgpu

import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import org.junit.jupiter.api.Test

/**
 * Serie roja evidence/gles-backend-red (orden del usuario 2026-12-08 «busca una alternativa a
 * webgpu y métela en ese visor — debe entregar la misma o mayor calidad que WebGPU»): the
 * backend-selection contract. The EXPERIMENTAL viewer renders through the native GLES
 * backend; the androidx.webgpu (Dawn) renderer that five fix cycles propped up is retired from
 * the EXPERIMENTAL path. The HQ viewer's ca.mpreg engine is NOT part of this axis (R10 —
 * its own backend stays untouched).
 */
class ExperimentalRendererPolicyTest {

    @Test
    fun `the EXPERIMENTAL viewer renders through the native GLES backend`() {
        ExperimentalRendererPolicy.renderer() shouldBe ExperimentalRendererPolicy.Renderer.GLES
    }

    @Test
    fun `the retired androidx webgpu backend is never selected for the EXPERIMENTAL`() {
        ExperimentalRendererPolicy.renderer() shouldNotBe ExperimentalRendererPolicy.Renderer.ANDROIDX_WEBGPU
    }

    @Test
    fun `the GLES backend still probes the runtime before staying up - the fallback stays armed`() {
        ExperimentalRendererPolicy.requiresRuntimeProbe(ExperimentalRendererPolicy.Renderer.GLES) shouldBe true
    }
}

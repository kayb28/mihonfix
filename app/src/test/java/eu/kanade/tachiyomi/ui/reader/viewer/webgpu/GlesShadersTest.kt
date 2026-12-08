package eu.kanade.tachiyomi.ui.reader.viewer.webgpu

import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldStartWith
import org.junit.jupiter.api.Test

/**
 * The GLSL source contract of the GLES backend — the guard of the fork.65 fix. A JVM test
 * cannot compile GLSL, but it CAN hold the sources to the grammar rules every Android driver
 * enforces, which are exactly the rules the fork.64 device round caught the backend breaking:
 * the QUAD constructor's argument list shipped with a trailing comma before the closing
 * parenthesis, glCompileShader failed on the user's phone, and every chapter open degraded
 * the EXPERIMENTAL viewer to HQ («El visor experimental no puede dibujar en esta sesión;
 * usando HQ»). CI never saw it — the unit tests run without a real GL — so the invariants
 * live here as pure source checks.
 */
class GlesShadersTest {

    @Test
    fun `version directive is byte zero of both sources`() {
        // Drivers differ on how much whitespace they tolerate before #version, so the
        // directive must be the source's first line, not merely its first statement.
        GlesShaders.VERTEX_SHADER shouldStartWith "#version 300 es\n"
        GlesShaders.FRAGMENT_SHADER shouldStartWith "#version 300 es\n"
    }

    @Test
    fun `no constructor argument list ends with a trailing comma`() {
        // The GLSL ES 3.00 grammar has no production for a comma before the closing
        // parenthesis of a constructor or function call — the exact fork.64 failure: ANGLE,
        // Mali, PowerVR and Adreno all reject it with a syntax error, glCompileShader fails,
        // and the reader degrades to HQ on every chapter open.
        trailingCommas(GlesShaders.VERTEX_SHADER) shouldBe emptyList()
        trailingCommas(GlesShaders.FRAGMENT_SHADER) shouldBe emptyList()
    }

    @Test
    fun `sources are pure ASCII with balanced parentheses`() {
        listOf(GlesShaders.VERTEX_SHADER, GlesShaders.FRAGMENT_SHADER).forEach { source ->
            source.all { it.code in 0..127 } shouldBe true
            source.count { it == '(' } shouldBe source.count { it == ')' }
        }
    }

    /** Every comma that only has whitespace between itself and a closing parenthesis. */
    private fun trailingCommas(source: String): List<String> =
        Regex(",\\s*\\)").findAll(source).map { it.value }.toList()
}

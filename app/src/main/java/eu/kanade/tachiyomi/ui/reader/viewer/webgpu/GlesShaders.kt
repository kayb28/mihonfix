package eu.kanade.tachiyomi.ui.reader.viewer.webgpu

/**
 * The GLSL ES 3.00 sources of the GLES backend, pure JVM on purpose (the T-15.5 shape): the
 * renderer compiles them as-is, and a JVM test ([GlesShadersTest]) holds them to the grammar
 * rules the Android drivers actually enforce. Those rules are exactly the ones the fork.64
 * device round caught the backend breaking — the user's «El visor experimental no puede
 * dibujar en esta sesión; usando HQ» was a glCompileShader failure: the QUAD constructor's
 * argument list ended with a comma before the closing parenthesis, a form the GLSL ES 3.00
 * grammar has no production for (ANGLE, Mali, PowerVR and Adreno all reject it with a
 * syntax error). CI never caught it because the unit tests run without a real GL, so the
 * invariants live here as a pure contract instead: `#version` first line, no trailing comma
 * in any constructor list, pure ASCII.
 */
internal object GlesShaders {

    /**
     * The vertex stage — the WebGPU pipeline's same quad, same UV flip. Starts at
     * `#version 300 es` (drivers differ on how much whitespace they tolerate before the
     * directive, so the directive is byte 0) and its constructor lists carry no trailing
     * comma.
     */
    val VERTEX_SHADER = """
        #version 300 es
        uniform vec4 uQuad;
        out vec2 vUv;
        const vec2 QUAD[6] = vec2[6](
            vec2(-1.0, -1.0),
            vec2(1.0, -1.0),
            vec2(-1.0, 1.0),
            vec2(-1.0, 1.0),
            vec2(1.0, -1.0),
            vec2(1.0, 1.0)
        );
        void main() {
            vec2 unit = QUAD[gl_VertexID];
            gl_Position = vec4(unit * uQuad.xy + uQuad.zw, 0.0, 1.0);
            // Decoder frames are top-first while NDC is y-up: flip v to keep pages upright.
            vUv = vec2(unit.x * 0.5 + 0.5, 0.5 - unit.y * 0.5);
        }
    """.trimIndent()

    /** The fragment stage — the WebGPU pipeline's same sampling, same color math. */
    val FRAGMENT_SHADER = """
        #version 300 es
        #ifdef GL_FRAGMENT_PRECISION_HIGH
        precision highp float;
        #else
        precision mediump float;
        #endif
        in vec2 vUv;
        uniform sampler2D uPage;
        uniform vec2 uColorOp;
        out vec4 outColor;
        void main() {
            vec4 color = texture(uPage, vUv);
            // Same order the stock ColorMatrix composes them: grayscale first (saturation 0,
            // the same luminance weights ColorMatrix.setToSaturation uses), then color
            // inversion.
            float gray = dot(color.rgb, vec3(0.213, 0.715, 0.072));
            color.rgb = mix(color.rgb, vec3(gray), uColorOp.x);
            color.rgb = mix(color.rgb, vec3(1.0) - color.rgb, uColorOp.y);
            outColor = color;
        }
    """.trimIndent()
}

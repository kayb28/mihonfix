package eu.kanade.tachiyomi.ui.reader.viewer.webgpu

import kotlin.math.max

/**
 * SKELETON of the GLES texture-quality policy (serie roja evidence/gles-backend-red): the
 * filtering the EXPERIMENTAL viewer's page textures get.
 *
 * Current behavior (fork.63, androidx.webgpu/Dawn): the WebGPU sampler was plain bilinear —
 * `magFilter = Linear, minFilter = Linear`, NO mipmaps, NO anisotropy — so every minified draw
 * (a page drawn smaller than its pixels, the usual fit-zoom on a phone) aliased, and the whole
 * upload path re-packed every tile's rows to Dawn's 256-byte copy stride in a CPU staging
 * buffer. This skeleton answers exactly what the fork does TODAY; the contract tests of the
 * serie roja demand the GLES quality answers and fail against it.
 */
object GlesTextureQualityPolicy {

    /** The minification ratio above which a mipmap chain pays for itself. */
    const val MIPMAP_TEXELS_PER_PIXEL_THRESHOLD = 1.25f

    /** The filtering of one page texture. */
    enum class Filter {
        /** Nearest texel — never used for pages (parity floor forbids it). */
        NEAREST,

        /** Plain bilinear — the WebGPU-era baseline. */
        LINEAR,

        /** Bilinear magnification + trilinear minification across a mipmap chain. */
        TRILINEAR,
    }

    /** A texture's full filtering setup: min/mag filter plus anisotropy when the device has it. */
    data class TextureFilterPlan(
        val minFilter: Filter,
        val magFilter: Filter,
        val anisotropy: Float?,
    )

    /**
     * How many texels of the texture land on each output pixel along the more demanding axis.
     * Below 1 the draw magnifies (zoom-in), above 1 it minifies (fit-zoom of a big page).
     */
    fun texelsPerPixel(textureWidth: Int, textureHeight: Int, quadWidthPx: Float, quadHeightPx: Float): Float {
        val w = textureWidth / max(quadWidthPx, 1f)
        val h = textureHeight / max(quadHeightPx, 1f)
        return max(w, h)
    }

    /** Today: no mipmap chain is ever generated (WebGPU-era behavior). */
    fun shouldGenerateMipmap(texelsPerPixel: Float): Boolean = false

    /** The min filter of a texture that did (or did not) get its mipmap chain. */
    fun minFilter(mipmapped: Boolean): Filter = Filter.LINEAR

    /** The magnification filter — always bilinear, today like before. */
    fun magFilter(): Filter = Filter.LINEAR

    /** Today: no anisotropic filtering on any device (WebGPU-era behavior). */
    fun anisotropy(hasExtension: Boolean, deviceMax: Int): Float? = null
}

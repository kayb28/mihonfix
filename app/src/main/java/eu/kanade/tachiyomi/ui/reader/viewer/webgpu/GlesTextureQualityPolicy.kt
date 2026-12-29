package eu.kanade.tachiyomi.ui.reader.viewer.webgpu

import kotlin.math.max

/**
 * Texture-quality policy of the GLES backend (orden del usuario 2026-12-08: «debe entregar
 * la misma o mayor calidad que WebGPU»), in two tiers.
 *
 * PARITY — the «misma calidad» floor: every draw the old WebGPU sampler handled bilinearly
 * stays bit-for-bit bilinear. Magnification is always GL_LINEAR (zoom sharpness comes from
 * the full-resolution texture, never resampled), a texture without a mipmap chain keeps
 * GL_LINEAR minification, and NEAREST is never used for pages.
 *
 * SUPERIORITY — the «o mayor» ceiling: a MINIFIED draw (fit-zoom of a big page — the usual
 * phone case, roughly 2-12 texels per pixel) generates the texture's mipmap chain and
 * upgrades minification to trilinear (GL_LINEAR_MIPMAP_LINEAR), and a device exposing
 * GL_EXT_texture_filter_anisotropic filters anisotropically. The WebGPU-era sampler was
 * plain bilinear on both axes — every minified page aliased and shimmered; the mipmap chain
 * is the classic, strictly-higher-quality fix and it only ever engages past 1.25 texels per
 * pixel, so 1:1 and zoomed draws never touch it (no memory cost, no path change).
 *
 * The mipmap chain is generated LAZILY at draw time — only the tiles a frame actually draws
 * minified pay the chain (a hi-res rest overlay drawn 1:1 never generates one), and a tile
 * only generates it once ([GlesSurfaceRenderer] marks the tile).
 */
object GlesTextureQualityPolicy {

    /**
     * The minification ratio (texels landing on one output pixel) above which a mipmap chain
     * pays for itself. Above 1.25: visible aliasing. At or below: the draw is close enough to
     * 1:1 that plain bilinear is what the WebGPU path did — stay parity, save the memory.
     */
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
        if (textureWidth <= 0 || textureHeight <= 0) return 0f
        val quadW = if (quadWidthPx.isFinite()) max(quadWidthPx, 1f) else 1f
        val quadH = if (quadHeightPx.isFinite()) max(quadHeightPx, 1f) else 1f
        return max(textureWidth / quadW, textureHeight / quadH)
    }

    /** A mipmap chain is generated only for genuinely minified draws. */
    fun shouldGenerateMipmap(texelsPerPixel: Float): Boolean =
        texelsPerPixel.isFinite() && texelsPerPixel > MIPMAP_TEXELS_PER_PIXEL_THRESHOLD

    /** The min filter of a texture that did (or did not) get its mipmap chain. */
    fun minFilter(mipmapped: Boolean): Filter = if (mipmapped) Filter.TRILINEAR else Filter.LINEAR

    /** The magnification filter — always bilinear, zoom sharpness comes from the native texels. */
    fun magFilter(): Filter = Filter.LINEAR

    /**
     * The anisotropic-filtering amount a page texture gets: the device's own maximum when the
     * extension exists and is usable (>= 2x), nothing otherwise. Anisotropy only sharpens
     * oblique/minified sampling — never worse than the WebGPU sampler, better where it applies.
     */
    fun anisotropy(hasExtension: Boolean, deviceMax: Int): Float? {
        if (!hasExtension || deviceMax < 2) return null
        return deviceMax.coerceAtMost(16).toFloat()
    }
}

package eu.kanade.tachiyomi.ui.reader.viewer.webgpu

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

/**
 * Serie roja evidence/gles-backend-red (orden del usuario 2026-12-08 «busca una alternativa a
 * webgpu y métela en ese visor — debe entregar la misma o mayor calidad que WebGPU»): the
 * texture-quality contract, in two tiers.
 *
 * PARITY (the «misma calidad» floor): the WebGPU sampler was bilinear — GL_LINEAR on both
 * axes — so every not-minified draw must stay bit-for-bit bilinear: magnification always
 * LINEAR, min filter at least LINEAR, NEAREST forbidden for pages.
 *
 * SUPERIORITY (the «o mayor» ceiling): a minified draw (fit-zoom of a big page — the usual
 * phone case, ~2-12 texels per pixel) generates the texture's mipmap chain and upgrades min
 * filtering to trilinear, and a device exposing GL_EXT_texture_filter_anisotropic filters
 * anisotropically. The WebGPU-era path aliased on exactly those draws.
 */
class GlesTextureQualityPolicyTest {

    @Test
    fun `magnification always filters bilinear - the parity floor with the WebGPU sampler`() {
        GlesTextureQualityPolicy.magFilter() shouldBe GlesTextureQualityPolicy.Filter.LINEAR
    }

    @Test
    fun `a texture without mipmaps keeps plain bilinear min filtering - bit for bit`() {
        GlesTextureQualityPolicy.minFilter(mipmapped = false) shouldBe GlesTextureQualityPolicy.Filter.LINEAR
    }

    @Test
    fun `a texture with mipmaps filters trilinear - strictly above the WebGPU baseline`() {
        GlesTextureQualityPolicy.minFilter(mipmapped = true) shouldBe GlesTextureQualityPolicy.Filter.TRILINEAR
    }

    @Test
    fun `a minified draw generates its mipmap chain - the p2 band drawn at fit zoomes 2 texels per px`() {
        // 800x16384 band drawn over a 400x8192 px quad: 2 texels per pixel on both axes.
        val ratio = GlesTextureQualityPolicy.texelsPerPixel(800, 16384, 400f, 8192f)
        ratio shouldBe 2.0f
        GlesTextureQualityPolicy.shouldGenerateMipmap(ratio) shouldBe true
    }

    @Test
    fun `a 1x draw never generates mipmaps - the not-minified path stays bit for bit`() {
        GlesTextureQualityPolicy.shouldGenerateMipmap(1.0f) shouldBe false
        GlesTextureQualityPolicy.texelsPerPixel(1080, 1920, 1080f, 1920f) shouldBe 1.0f
    }

    @Test
    fun `a magnified draw never generates mipmaps - zoom-in sharpness comes from the full-res texels`() {
        GlesTextureQualityPolicy.shouldGenerateMipmap(0.5f) shouldBe false
        GlesTextureQualityPolicy.texelsPerPixel(1080, 1920, 2160f, 3840f) shouldBe 0.5f
    }

    @Test
    fun `the mipmap threshold sits above 1 texel per px - borderline draws stay parity`() {
        GlesTextureQualityPolicy.shouldGenerateMipmap(1.1f) shouldBe false
        GlesTextureQualityPolicy.shouldGenerateMipmap(
            GlesTextureQualityPolicy.MIPMAP_TEXELS_PER_PIXEL_THRESHOLD,
        ) shouldBe
            false
        GlesTextureQualityPolicy.shouldGenerateMipmap(2.0f) shouldBe true
    }

    @Test
    fun `texels per px is the max of both axes - a wide band minifies by its height`() {
        // 800x16384 band drawn over a 800x4096 px quad: 4 texels per pixel along y.
        GlesTextureQualityPolicy.texelsPerPixel(800, 16384, 800f, 4096f) shouldBe 4.0f
    }

    @Test
    fun `anisotropy is applied when the device exposes the extension`() {
        GlesTextureQualityPolicy.anisotropy(hasExtension = true, deviceMax = 16) shouldBe 16f
    }

    @Test
    fun `anisotropy stays off when the extension is missing - parity with the WebGPU sampler`() {
        GlesTextureQualityPolicy.anisotropy(hasExtension = false, deviceMax = 16) shouldBe null
    }

    @Test
    fun `anisotropy never applies without a usable device maximum`() {
        GlesTextureQualityPolicy.anisotropy(hasExtension = true, deviceMax = 0) shouldBe null
        GlesTextureQualityPolicy.anisotropy(hasExtension = true, deviceMax = 1) shouldBe null
    }
}

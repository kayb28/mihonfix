package eu.kanade.tachiyomi.ui.reader.viewer.webgpu

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

/**
 * Tests por comportamiento de ImageHeaderDimensionsPolicy (S1, orden 2026-12-04 + enmienda
 * v3) sobre BYTES REALES de la clase de la repro: un JPEG 800×49740 es la página exacta
 * reportada por el usuario («Subiendo de Nivel 10.000 años», cap. 373, pág. 2). El decoder
 * real (ca.mpreg.imagedecoder) es nativo y Android-only, así que no corre en JVM — el parse
 * independiente de la cabecera se prueba contra los bytes reales del archivo, que es lo que
 * el fix loguea como «dimensiones reales».
 */
class ImageHeaderDimensionsPolicyTest {

    private fun resourceBytes(name: String): ByteArray =
        javaClass.classLoader!!.getResourceAsStream("s1/$name")!!.use { it.readBytes() }

    private fun parse(name: String) =
        ImageHeaderDimensionsPolicy.parse(resourceBytes(name))

    @Test
    fun `JPEG real 800x49740 — la clase exacta de la repro`() {
        val dims = parse("strip_800x49740.jpg")!!
        assertEquals(800, dims.width)
        assertEquals(49740, dims.height)
    }

    @Test
    fun `JPEG real 800x49740 progresivo`() {
        val dims = parse("strip_800x49740_prog.jpg")!!
        assertEquals(800, dims.width)
        assertEquals(49740, dims.height)
    }

    @Test
    fun `JPEG apaisado — el orden ancho por alto es el del fichero`() {
        val dims = parse("wide_4000x300.jpg")!!
        assertEquals(4000, dims.width)
        assertEquals(300, dims.height)
    }

    @Test
    fun `PNG real`() {
        val dims = parse("page_800x1200.png")!!
        assertEquals(800, dims.width)
        assertEquals(1200, dims.height)
    }

    @Test
    fun `WebP con pérdida (VP8) real`() {
        val dims = parse("page_800x1200.webp")!!
        assertEquals(800, dims.width)
        assertEquals(1200, dims.height)
    }

    @Test
    fun `WebP sin pérdida (VP8L) real`() {
        val dims = parse("page_800x1200_ll.webp")!!
        assertEquals(800, dims.width)
        assertEquals(1200, dims.height)
    }

    @Test
    fun `GIF real`() {
        val dims = parse("page_800x1200.gif")!!
        assertEquals(800, dims.width)
        assertEquals(1200, dims.height)
    }

    @Test
    fun `truncado antes del SOF devuelve null`() {
        assertNull(parse("truncated.jpg"))
    }

    @Test
    fun `basura devuelve null`() {
        assertNull(ImageHeaderDimensionsPolicy.parse(ByteArray(64) { 0x7F }))
        assertNull(ImageHeaderDimensionsPolicy.parse(ByteArray(0)))
    }
}

package eu.kanade.tachiyomi.ui.reader.loader

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/**
 * JVM tests for the rescue's URL joining (D-13 + ronda-2 Q6): absolute URLs
 * stand, relative ones join with one slash, and a protocol-relative URL
 * inherits the source's own scheme instead of a forced https.
 */
class TextChapterRescueTest {

    @Test
    fun `absolute urls stand`() {
        assertEquals(
            "https://otro.example/cap-1",
            TextChapterRescue.joinUrl("https://fuente.example", "https://otro.example/cap-1"),
        )
        assertEquals(
            "http://otro.example/cap-1",
            TextChapterRescue.joinUrl("https://fuente.example", "http://otro.example/cap-1"),
        )
    }

    @Test
    fun `relative urls join with one slash`() {
        assertEquals("https://fuente.example/cap-1", TextChapterRescue.joinUrl("https://fuente.example/", "/cap-1"))
        assertEquals("https://fuente.example/cap-1", TextChapterRescue.joinUrl("https://fuente.example", "cap-1"))
    }

    @Test
    fun `protocol relative urls inherit the source scheme`() {
        assertEquals(
            "http://cdn.example/cap-1",
            TextChapterRescue.joinUrl("http://fuente.example", "//cdn.example/cap-1"),
        )
        assertEquals(
            "https://cdn.example/cap-1",
            TextChapterRescue.joinUrl("https://fuente.example", "//cdn.example/cap-1"),
        )
    }
}

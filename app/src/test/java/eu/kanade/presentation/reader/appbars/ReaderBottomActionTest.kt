package eu.kanade.presentation.reader.appbars

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Tests por comportamiento de ReaderBottomAction (adaptado de J2K
 * ReaderBottomButton.kt:10-24 @ b83defe42b2, Apache-2.0; catálogo acotado al fork).
 */
class ReaderBottomActionTest {

    @Test
    fun `el default es la barra actual del fork`() {
        assertEquals(
            setOf("rm", "rot", "cb", "st"),
            ReaderBottomAction.DEFAULT_VALUES,
        )
    }

    @Test
    fun `resolve conserva el orden del catalogo independientemente del orden del set`() {
        assertEquals(
            listOf(
                ReaderBottomAction.ReadingMode,
                ReaderBottomAction.Rotation,
                ReaderBottomAction.CropBorders,
                ReaderBottomAction.Settings,
            ),
            ReaderBottomAction.resolve(setOf("st", "cb", "rot", "rm")),
        )
    }

    @Test
    fun `resolve ignora valores desconocidos`() {
        assertEquals(
            listOf(ReaderBottomAction.Settings, ReaderBottomAction.WebView),
            ReaderBottomAction.resolve(setOf("st", "wv", "zzz", "legacy_button")),
        )
    }

    @Test
    fun `resolve con set vacio deja la barra sin botones`() {
        assertTrue(ReaderBottomAction.resolve(emptySet()).isEmpty())
    }

    @Test
    fun `resolve con el set completo devuelve el catalogo entero`() {
        assertEquals(
            ReaderBottomAction.entries,
            ReaderBottomAction.resolve(ReaderBottomAction.entries.map { it.value }.toSet()),
        )
    }

    @Test
    fun `los valores son estables y no colisionan`() {
        assertEquals(7, ReaderBottomAction.entries.map { it.value }.toSet().size)
    }
}

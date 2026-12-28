package eu.kanade.tachiyomi.util.manga

import eu.kanade.tachiyomi.util.manga.ShortcutDestinationsPolicy.Destination
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Tests por comportamiento de ShortcutDestinationsPolicy (portado de J2K,
 * MangaShortcutManager.kt:32-40 @ b83defe42b2, Apache-2.0; adaptado al fork).
 */
class ShortcutDestinationsPolicyTest {

    private val manga = Destination.ResumeManga(mangaId = 42L, title = "Manga A")
    private val source = Destination.LastSource(sourceId = 1000L, name = "MHScans")
    private val installed = setOf(1000L, 1001L, 1002L)

    @Test
    fun `sin historial y sin fuente no se publica nada`() {
        assertTrue(
            ShortcutDestinationsPolicy.destinations(
                lastRead = null,
                lastSource = null,
                installedSourceIds = installed,
                maxDynamicShortcuts = 2,
            ).isEmpty(),
        )
    }

    @Test
    fun `solo con historial se publica seguir leyendo`() {
        assertEquals(
            listOf(manga),
            ShortcutDestinationsPolicy.destinations(manga, null, installed, 2),
        )
    }

    @Test
    fun `con ambos se publica seguir leyendo primero y ultima fuente despues`() {
        assertEquals(
            listOf(manga, source),
            ShortcutDestinationsPolicy.destinations(manga, source, installed, 2),
        )
    }

    @Test
    fun `la ultima fuente desinstalada no publica atajo`() {
        val desinstalada = Destination.LastSource(sourceId = 9999L, name = "Fuera")
        assertEquals(
            listOf(manga),
            ShortcutDestinationsPolicy.destinations(manga, desinstalada, installed, 2),
        )
    }

    @Test
    fun `sin historial la ultima fuente publicada sola`() {
        assertEquals(
            listOf(source),
            ShortcutDestinationsPolicy.destinations(null, source, installed, 2),
        )
    }

    @Test
    fun `hueco libre cero o negativo no publica nada`() {
        // Los estáticos del manifest consumen el presupuesto: sin hueco libre,
        // no se publica (y el manager retira los dinámicos previos).
        assertTrue(
            ShortcutDestinationsPolicy.destinations(manga, source, installed, 0).isEmpty(),
        )
        assertTrue(
            ShortcutDestinationsPolicy.destinations(manga, source, installed, -1).isEmpty(),
        )
    }

    @Test
    fun `con un solo hueco libre gana seguir leyendo`() {
        assertEquals(
            listOf(manga),
            ShortcutDestinationsPolicy.destinations(manga, source, installed, 1),
        )
    }

    @Test
    fun `con un solo hueco libre y sin historial gana la ultima fuente`() {
        assertEquals(
            listOf(source),
            ShortcutDestinationsPolicy.destinations(null, source, installed, 1),
        )
    }

    @Test
    fun `los ids de atajo son estables y no colisionan entre tipos`() {
        assertTrue(manga.shortcutId != source.shortcutId)
        assertEquals("resume-manga", manga.shortcutId)
        assertEquals("last-source", source.shortcutId)
    }

    @Test
    fun `el id no cambia cuando cambia el destino del mismo tipo`() {
        // Bloque H, medio 12: un id con el manga dentro dejaba huérfano el atajo
        // fijado en el launcher al cambiar el último manga leído.
        val otroManga = Destination.ResumeManga(mangaId = 777L, title = "Otro")
        val otraFuente = Destination.LastSource(sourceId = 2000L, name = "Otra")
        assertEquals(manga.shortcutId, otroManga.shortcutId)
        assertEquals(source.shortcutId, otraFuente.shortcutId)
    }

    @Test
    fun `la etiqueta corta usa el texto del destino recortado y cae al generico si viene vacio`() {
        // Bloque H, bajo 19: etiquetas cortas distinguibles entre destinos.
        assertEquals("Manga A", ShortcutDestinationsPolicy.shortLabel("Manga A", "Genérico"))
        assertEquals("Genérico", ShortcutDestinationsPolicy.shortLabel("", "Genérico"))
        assertEquals(
            ShortcutDestinationsPolicy.MAX_SHORT_LABEL_LENGTH,
            ShortcutDestinationsPolicy.shortLabel("x".repeat(100), "Genérico").length,
        )
    }
}

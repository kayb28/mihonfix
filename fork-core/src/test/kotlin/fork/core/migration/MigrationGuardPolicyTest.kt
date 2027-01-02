package fork.core.migration

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.time.Instant

/**
 * P0 correctivo (PROMPT 10, T-10.1..T-10.5): the migration decisions tested JVM-pure
 * (moved with the policy in T-15.5). Assertions are VERBATIM from the app-side test they
 * came from; the only seam change is the fixture: upstream Track/Chapter became local
 * fakes (the policy only passes tracks around, and Chapter enters flattened as
 * ChapterReadFacts with the same isRecognizedNumber >= 0 rule upstream Chapter applies).
 */
class MigrationGuardPolicyTest {

    // -------------------------------------------------------------- T-10.5 (P0-5)

    private fun chapter(id: Long, number: Double, read: Boolean) = MigrationGuardPolicy.ChapterReadFacts(
        // upstream Chapter.isRecognizedNumber: a non-negative number is recognized.
        isRecognizedNumber = number >= 0,
        chapterNumber = number,
        read = read,
    )

    @Test
    fun `T-10-5 readChapterNumbers counts only recognized numbers among read chapters`() {
        val chapters = listOf(
            chapter(1, 5.0, read = true),
            chapter(2, -1.0, read = true), // unrecognized number, read: must be ignored
            chapter(3, 0.0, read = false),
        )
        assertEquals(setOf(5.0), MigrationGuardPolicy.readChapterNumbers(chapters))
    }

    @Test
    fun `T-10-5 only unrecognized read chapters yield an empty set`() {
        // isRecognizedNumber is >= 0, so -1/-2 are unrecognized and never enter the set
        val chapters = listOf(chapter(1, -1.0, read = true), chapter(2, -2.0, read = true))
        assertEquals(emptySet<Double>(), MigrationGuardPolicy.readChapterNumbers(chapters))
    }

    @Test
    fun `AUD20-2 the read set is exact - a gap below the highest read number stays unread`() {
        // The old max rule marked EVERY target chapter <= 5.0 as read, including 2.0,
        // which the user never opened. The exact set carries only what was read.
        val chapters = listOf(
            chapter(1, 1.0, read = true),
            chapter(2, 2.0, read = false),
            chapter(3, 5.0, read = true),
        )
        val readNumbers = MigrationGuardPolicy.readChapterNumbers(chapters)
        assertEquals(setOf(1.0, 5.0), readNumbers)
        assertEquals(false, 2.0 in readNumbers)
    }

    // -------------------------------------------------------------- T-10.4 (P0-4)

    /** The seam's track fake: the policy never reads a track, only passes it around. */
    private data class FakeTrack(val id: Long, val mangaId: Long)

    private fun track(id: Long, mangaId: Long = 7L) = FakeTrack(id, mangaId)

    @Test
    fun `T-10-4 a migrated track is upserted`() {
        val original = track(1L)
        val migrated = original.copy(mangaId = 42L)
        val outcome = MigrationGuardPolicy.trackMigrationPlan(original, migrated)
        assertEquals(MigrationGuardPolicy.TrackOutcome.Upsert(migrated), outcome)
    }

    @Test
    fun `T-10-4 a null migration KEEPS the original track, not a silent drop`() {
        val original = track(1L)
        val outcome = MigrationGuardPolicy.trackMigrationPlan(original, migrated = null)
        assertTrue(outcome is MigrationGuardPolicy.TrackOutcome.KeptUnmigrated)
        assertEquals(original, (outcome as MigrationGuardPolicy.TrackOutcome.KeptUnmigrated).track)
    }

    // -------------------------------------------------------- T-X2 (PROMPT 14)

    /**
     * Red T-X2: «la protección «track no migrado» es código muerto». Con un tracker
     * mejorado que NO acepta la fuente destino, `EnhancedTracker.migrateTrack` devuelve
     * null; el elvis de hoy (`?: updatedTrack`) re-apunta el track al manga destino
     * aunque el tracker remoto siga apuntando al manga viejo. El resultado debe ser
     * KeptUnmigrated con el track ORIGINAL intacto (mangaId sin cambiar) → R6 aborta.
     */
    @Test
    fun `T-X2 an enhanced tracker that refuses the source KEEPS the original track`() {
        val original = track(1L, mangaId = 7L)
        val rePointed = original.copy(mangaId = 42L) // lo que el elvis persistiría hoy
        val outcome = MigrationGuardPolicy.trackMigrationPlan(
            track = original,
            migrated = null, // Kavita/Komga/Suwayomi no aceptan la fuente destino
            hasEnhancedTracker = true,
            rePointed = rePointed,
        )
        assertTrue(outcome is MigrationGuardPolicy.TrackOutcome.KeptUnmigrated)
        assertEquals(original, (outcome as MigrationGuardPolicy.TrackOutcome.KeptUnmigrated).track)
        assertEquals(7L, outcome.track.mangaId)
    }

    /**
     * Red T-X2 (complemento): SIN tracker mejorado, el track sí se re-apunta al target
     * (como antes) — el caso `service == null` debe seguir siendo un Upsert.
     */
    @Test
    fun `T-X2 without an enhanced tracker the track is re-pointed as before`() {
        val original = track(1L, mangaId = 7L)
        val rePointed = original.copy(mangaId = 42L)
        val outcome = MigrationGuardPolicy.trackMigrationPlan(
            track = original,
            migrated = null,
            hasEnhancedTracker = false,
            rePointed = rePointed,
        )
        assertEquals(MigrationGuardPolicy.TrackOutcome.Upsert(rePointed), outcome)
    }

    /** R6 debe verse bloqueado por el KeptUnmigrated del caso T-X2. */
    @Test
    fun `T-X2 a refused track blocks the effective replace`() {
        val original = track(1L, mangaId = 7L)
        val outcomes = listOf(
            MigrationGuardPolicy.trackMigrationPlan(
                track = original,
                migrated = null,
                hasEnhancedTracker = true,
                rePointed = original.copy(mangaId = 42L),
            ),
        )
        assertEquals(false, MigrationGuardPolicy.effectiveReplace(replace = true, outcomes = outcomes))
    }

    // -------------------------------------------------------------- R6 (D-B, PR #23)

    @Test
    fun `R6-D-B replace with every track migrated is effective`() {
        val outcomes = listOf(
            MigrationGuardPolicy.TrackOutcome.Upsert(track(1L, mangaId = 42L)),
            MigrationGuardPolicy.TrackOutcome.Upsert(track(2L, mangaId = 42L)),
        )
        assertEquals(true, MigrationGuardPolicy.effectiveReplace(replace = true, outcomes = outcomes))
    }

    @Test
    fun `R6-D-B replace with ONE failed track is NOT effective — the row is not replaced`() {
        val outcomes = listOf(
            MigrationGuardPolicy.TrackOutcome.Upsert(track(1L, mangaId = 42L)),
            MigrationGuardPolicy.TrackOutcome.KeptUnmigrated(track(2L)),
        )
        assertEquals(false, MigrationGuardPolicy.effectiveReplace(replace = true, outcomes = outcomes))
    }

    @Test
    fun `R6-D-B no tracks at all does not block replace`() {
        assertEquals(true, MigrationGuardPolicy.effectiveReplace(replace = true, outcomes = emptyList()))
    }

    @Test
    fun `R6-D-B without replace nothing changes`() {
        assertEquals(false, MigrationGuardPolicy.effectiveReplace(replace = false, outcomes = emptyList()))
    }

    // -------------------------------------------------------------- T-10.2 (P0-3)

    @Test
    fun `T-10-2 replace keeps the current favoriteAt`() {
        val cur = Instant.parse("2024-01-01T00:00:00Z")
        val now = Instant.parse("2026-11-28T00:00:00Z")
        assertEquals(
            cur,
            MigrationGuardPolicy.resolveFavoriteAt(
                replace = true,
                currentFavoriteAt = cur,
                targetFavoriteAt = null,
                now = now,
            ),
        )
        assertEquals(
            now,
            MigrationGuardPolicy.resolveFavoriteAt(
                replace = true,
                currentFavoriteAt = null,
                targetFavoriteAt = null,
                now = now,
            ),
        )
    }

    @Test
    fun `T-10-2 without replace a target already in the library keeps ITS favoriteAt`() {
        val cur = Instant.parse("2024-01-01T00:00:00Z")
        val tgt = Instant.parse("2025-06-01T00:00:00Z")
        val now = Instant.parse("2026-11-28T00:00:00Z")
        // regression: the target's own date survived; falling through to now() re-dated it
        assertEquals(
            tgt,
            MigrationGuardPolicy.resolveFavoriteAt(
                replace = false,
                currentFavoriteAt = null,
                targetFavoriteAt = tgt,
                now = now,
            ),
        )
        // T-X2 menor (PROMPT 14): the intent confirmed by this test's own title and
        // comment is that the target keeps ITS OWN date — the OLD assertion expected
        // `cur` (the SOURCE manga's date), so the target kept being re-dated, only to
        // another value. Preference order corrected to targetFavoriteAt first.
        assertEquals(
            tgt,
            MigrationGuardPolicy.resolveFavoriteAt(
                replace = false,
                currentFavoriteAt = cur,
                targetFavoriteAt = tgt,
                now = now,
            ),
        )
        assertEquals(
            now,
            MigrationGuardPolicy.resolveFavoriteAt(
                replace = false,
                currentFavoriteAt = null,
                targetFavoriteAt = null,
                now = now,
            ),
        )
    }

    // -------------------------------------------------------------- T-10.1 (P0-2)

    @Test
    fun `T-10-1 a target with zero chapters aborts the migration`() {
        val e = assertThrows(IllegalStateException::class.java) {
            MigrationGuardPolicy.requireTargetChapters(
                currentTitle = "Old Title",
                currentId = 7L,
                targetId = 42L,
                targetSource = 999L,
                chapterCount = 0,
            )
        }
        assertEquals(true, e.message!!.contains("Old Title"))
        assertEquals(true, e.message!!.contains("42"))
        assertEquals(true, e.message!!.contains("999"))
    }

    @Test
    fun `T-10-1 a target with chapters passes`() {
        // must not throw
        MigrationGuardPolicy.requireTargetChapters(
            currentTitle = "Old Title",
            currentId = 7L,
            targetId = 42L,
            targetSource = 999L,
            chapterCount = 3,
        )
    }
}

package fork.core.migration

import kotlin.time.Instant

/**
 * T-15.5 (PR de MigrationGuardPolicy, 1 de las 3 escaladas de ADR-001): the pure
 * migration decisions extracted from MigrateMangaUseCase (P0 correctivo, PROMPT 10,
 * T-10.1..T-10.5), moved to :fork-core. Upstream's [tachiyomi.domain.track.model.Track]
 * and [tachiyomi.domain.chapter.model.Chapter] live in non-pure modules, so the seam is:
 *  - the track functions are GENERIC on the track type (the policy only passes tracks
 *    around, it never reads them) — the use case keeps calling with Track;
 *  - [ChapterReadFacts] carries the three per-chapter facts readChapterNumbers reads,
 *    and the use case flattens its Chapter list into it (one map call).
 * Behavior is unchanged; the tests moved with the policy (fixtures swapped by the seam's
 * fakes, assertions verbatim).
 *
 * No Android, no interactors, no database — the guards stay JVM-testable.
 */
object MigrationGuardPolicy {

    // ---------------------------------------------------------------- T-10.1 (P0-2)

    /**
     * P0-2: a target with zero chapters must abort the migration BEFORE the destructive
     * step — with `replace = true` the old manga leaves the library and an empty target
     * would strand the user's read state (data loss, not a cosmetic bug).
     */
    fun requireTargetChapters(
        currentTitle: String,
        currentId: Long,
        targetId: Long,
        targetSource: Long,
        chapterCount: Int,
    ) {
        if (chapterCount <= 0) {
            throw IllegalStateException(
                "Cannot migrate '$currentTitle' ($currentId): " +
                    "target $targetId has no chapters (source $targetSource)",
            )
        }
    }

    // ---------------------------------------------------------------- T-10.2 (P0-3)

    /**
     * P0-3: `favoriteAt` of the target. With `replace = false` over a target already in
     * the library, the TARGET's own date must survive (T-X2 menor: the previous order
     * preferred `currentFavoriteAt` — the SOURCE manga's date — so the target kept being
     * re-dated, only to a different value). `now()` is the last resort.
     */
    fun resolveFavoriteAt(
        replace: Boolean,
        currentFavoriteAt: Instant?,
        targetFavoriteAt: Instant?,
        now: Instant,
    ): Instant = when {
        replace -> currentFavoriteAt ?: now
        else -> targetFavoriteAt ?: currentFavoriteAt ?: now
    }

    // ---------------------------------------------------------------- T-10.4 (P0-4)

    /** What to do with one track after the enhanced tracker's migration attempt. */
    sealed interface TrackOutcome<T> {
        /** The migrated track is ready to upsert (service returned a migrated copy). */
        data class Upsert<T>(val track: T) : TrackOutcome<T>

        /** The migration returned null: the ORIGINAL track survives untouched, with a log line. */
        data class KeptUnmigrated<T>(val track: T) : TrackOutcome<T>
    }

    /**
     * P0-4: a `null` from `migrateTrack` must not silently drop the tracking follow —
     * the plan keeps the original track and flags it so the use case logs one warning.
     */
    fun <T> trackMigrationPlan(track: T, migrated: T?): TrackOutcome<T> =
        if (migrated != null) TrackOutcome.Upsert(migrated) else TrackOutcome.KeptUnmigrated(track)

    /**
     * T-X2: the full plan, distinguishing the TWO cases the use case's
     * `service?.migrateTrack(...) ?: updatedTrack` elvis collapses into one `null`:
     * - NO enhanced tracker for this track ([hasEnhancedTracker] = false): the plain
     *   re-point ([rePointed], the track copied to the target mangaId) is migrated as
     *   before → Upsert.
     * - An enhanced tracker whose `migrateTrack` returned null (it does not accept the
     *   target source): the ORIGINAL track survives INTACT and the replace must abort
     *   (R6) — never re-point a track the tracker did not migrate.
     *
     * History (T-X2 red→green, fixed in the PR that introduced it): the use case used to
     * collapse the two null cases with one elvis (`service?.migrateTrack(...) ?:
     * updatedTrack`) — the tracker's null silently re-pointed the track, KeptUnmigrated
     * was unreachable and R6 never fired. This overload distinguishes them; the use
     * case calls it since T-X2 verde.
     */
    fun <T> trackMigrationPlan(
        track: T,
        migrated: T?,
        hasEnhancedTracker: Boolean,
        rePointed: T,
    ): TrackOutcome<T> = when {
        // No enhanced tracker for this track: the plain re-point migrates as before.
        !hasEnhancedTracker -> TrackOutcome.Upsert(rePointed)
        // The tracker migrated the track: upsert the migrated copy.
        migrated != null -> TrackOutcome.Upsert(migrated)
        // An enhanced tracker that does NOT accept the target source: the ORIGINAL track
        // survives untouched and R6 aborts the replace — the tracker's remote row still
        // points at the old manga, so re-pointing the local track would break tracking.
        else -> TrackOutcome.KeptUnmigrated(track)
    }

    // ---------------------------------------------------------------- R6 (D-B, PR #23)

    /**
     * R6 (D-B): the EFFECTIVE replace decision. Tracks are migrated BEFORE the destructive
     * updateManga; if ANY track could not be migrated, the row is NOT replaced — the
     * original source stays and the caller marks the migration for review with the motivo.
     */
    fun effectiveReplace(replace: Boolean, outcomes: List<TrackOutcome<*>>): Boolean =
        replace && outcomes.all { it is TrackOutcome.Upsert }

    // ---------------------------------------------------------------- T-10.5 (P0-5)

    /**
     * The seam of upstream's Chapter for P0-5: the three facts readChapterNumbers
     * reads. The use case flattens its Chapter list into this (one map call);
     * upstream models never enter this module.
     */
    data class ChapterReadFacts(
        val read: Boolean,
        val isRecognizedNumber: Boolean,
        val chapterNumber: Double,
    )

    /**
     * P0-5 + AUD20-#2: the EXACT set of chapter numbers read on the source manga,
     * counted ONLY among recognized numbers. The previous rule carried over a
     * single maximum and marked every target chapter ≤ max as read — chapters the
     * user never opened (skipped arcs, gaps in the source's numbering) came out of
     * the migration marked read. A read chapter with `chapterNumber <= 0`
     * (unrecognized) never enters the set, so it cannot taint the ≤ 0 range either.
     */
    fun readChapterNumbers(prevChapters: List<ChapterReadFacts>): Set<Double> = prevChapters
        .filter { it.read && it.isRecognizedNumber }
        .mapTo(mutableSetOf()) { it.chapterNumber }
}

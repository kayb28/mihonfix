package mihon.domain.migration.usecases

import tachiyomi.domain.chapter.model.Chapter
import tachiyomi.domain.track.model.Track
import kotlin.time.Instant

/**
 * P0 correctivo (PROMPT 10, T-10.1..T-10.5): pure migration decisions extracted from
 * MigrateMangaUseCase so each guard is JVM-testable (MigrationGuardPolicyTest) and the
 * use case keeps only orchestration. No Android, no interactors, no database.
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
    sealed interface TrackOutcome {
        /** The migrated track is ready to upsert (service returned a migrated copy). */
        data class Upsert(val track: Track) : TrackOutcome

        /** The migration returned null: the ORIGINAL track survives untouched, with a log line. */
        data class KeptUnmigrated(val track: Track) : TrackOutcome
    }

    /**
     * P0-4: a `null` from `migrateTrack` must not silently drop the tracking follow —
     * the plan keeps the original track and flags it so the use case logs one warning.
     */
    fun trackMigrationPlan(track: Track, migrated: Track?): TrackOutcome =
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
     * History (T-X2 red→green, fixed in this PR): the use case used to collapse the two
     * null cases with one elvis (`service?.migrateTrack(...) ?: updatedTrack`) — the
     * tracker's null silently re-pointed the track, KeptUnmigrated was unreachable and
     * R6 never fired. This overload distinguishes them; the use case calls it since
     * T-X2 verde.
     */
    fun trackMigrationPlan(
        track: Track,
        migrated: Track?,
        hasEnhancedTracker: Boolean,
        rePointed: Track,
    ): TrackOutcome = when {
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
    fun effectiveReplace(replace: Boolean, outcomes: List<TrackOutcome>): Boolean =
        replace && outcomes.all { it is TrackOutcome.Upsert }

    // ---------------------------------------------------------------- T-10.5 (P0-5)

    /**
     * P0-5: the highest READ chapter number carried over to the target, counted ONLY
     * among recognized numbers. A read chapter with `chapterNumber <= 0` (unrecognized)
     * would otherwise clamp `maxChapterRead` at ≤ 0 and mark every ≤ 0 target chapter
     * as read in one stroke.
     */
    fun maxChapterRead(prevChapters: List<Chapter>): Double? = prevChapters
        .filter { it.read && it.isRecognizedNumber }
        .maxOfOrNull { it.chapterNumber }
}

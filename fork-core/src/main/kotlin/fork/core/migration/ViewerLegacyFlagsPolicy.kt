package fork.core.migration

/**
 * Decides what the one-shot legacy viewer-flag migration must do on a given
 * launch (audit G, hallazgos 9 y 16), pure (ADR-001).
 *
 * The unified viewer-mode key is written once from the legacy flags
 * (`WebGpuViewerModeMigration` in the app module). Two holes remained:
 *
 * - A legacy-era backup restored AFTER the migration never took effect: the
 *   unified key was already set, so the restored legacy flags were ignored
 *   forever and the restore silently did nothing for the viewer mode.
 * - Nothing recorded WHICH legacy values the migration had consumed, so a
 *   later change of the legacy keys (a restore is the realistic cause) was
 *   indistinguishable from the flags the migration itself had read.
 *
 * The wiring stores [snapshot] of the consumed legacy pair as app state
 * (never backed up). On each launch this policy compares the recorded
 * snapshot with the legacy pair present now:
 *
 * - unified key unset → [Action.MIGRATE]: first launch, run the migration.
 * - snapshot missing → [Action.RECORD_SNAPSHOT]: an install that migrated
 *   before snapshots existed; record the current pair, never touch the mode
 *   (the user may have changed it since the migration).
 * - snapshot differs → [Action.REMIGRATE]: the legacy keys changed after
 *   being consumed (late backup restore); re-derive the mode from them.
 * - snapshot matches → [Action.NONE].
 */
object ViewerLegacyFlagsPolicy {

    enum class Action {
        MIGRATE,
        RECORD_SNAPSHOT,
        REMIGRATE,
        NONE,
    }

    /** Stable encoding of a legacy flag pair, e.g. (true, false) → "10". */
    fun snapshot(legacyExperimental: Boolean, legacyHq: Boolean): String =
        "${if (legacyExperimental) '1' else '0'}${if (legacyHq) '1' else '0'}"

    fun decide(
        unifiedSet: Boolean,
        recordedSnapshot: String?,
        legacyExperimental: Boolean,
        legacyHq: Boolean,
    ): Action = when {
        !unifiedSet -> Action.MIGRATE
        recordedSnapshot == null -> Action.RECORD_SNAPSHOT
        recordedSnapshot != snapshot(legacyExperimental, legacyHq) -> Action.REMIGRATE
        else -> Action.NONE
    }
}

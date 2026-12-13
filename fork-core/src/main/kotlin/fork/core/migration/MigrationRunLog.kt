package fork.core.migration

/**
 * The traceability record of one bulk-migration run (fork.77, the commission of
 * 2026-12-12): the owner could not tell what had been resolved, what was about
 * to be applied, or what stopping had thrown away — with 100 titles the run was
 * unauditable.
 *
 * One entry per library title the run touched. [Outcome] states what actually
 * happened to it; the rest of the fields are the evidence the owner asked to
 * see BEFORE confirming: which mirror was chosen, where it came from, the
 * chapter counts on both sides and the match confidence.
 */
data class MigrationRunLogEntry(
    /** The library manga's id — the stable key the run updates rows by. */
    val mangaId: Long,
    /** The library title this entry is about (the source of the migration). */
    val title: String,
    /** The origin source name the title is leaving. */
    val originSource: String,
    /** The destination source name chosen for it; null when nothing was chosen. */
    val destinationSource: String?,
    /** The destination mirror's title, when a destination exists. */
    val destinationTitle: String?,
    /** Chapters the library copy had. */
    val chaptersBefore: Int,
    /** Chapters the destination mirror has (0 when unknown or broken). */
    val chaptersAfter: Int,
    /** The match similarity in [0, 1]; null for a manual pick. */
    val similarity: Double?,
    /** What happened to this title in the run. */
    val outcome: Outcome,
) {
    /** The states one title's migration can end a run in. */
    enum class Outcome {
        /** Migrated onto its destination. */
        APPLIED,

        /** The run was stopped before this title was applied — what stopping discards. */
        DISCARDED,

        /** Not auto-migrated: the destination sheet did not load (fork.77 correction 4). */
        SHEET_ERROR,

        /** The migration was attempted and threw (network, source down). */
        ERROR,

        /** Chosen but still waiting for its turn when the log was consulted. */
        PENDING,

        /** Not part of the run: review candidates the bulk action leaves on the list. */
        SKIPPED,
    }
}

/**
 * Pure rollups over a run's entries: the counters the run screen and the
 * post-run summary show (fork.77: «resumen de la corrida (migrados,
 * descartados, errores de ficha) consultable después, no solo un toast»).
 */
object MigrationRunLogSummary {
    fun applied(entries: List<MigrationRunLogEntry>): Int = entries.count {
        it.outcome ==
            MigrationRunLogEntry.Outcome.APPLIED
    }
    fun discarded(entries: List<MigrationRunLogEntry>): Int = entries.count {
        it.outcome ==
            MigrationRunLogEntry.Outcome.DISCARDED
    }
    fun sheetErrors(entries: List<MigrationRunLogEntry>): Int = entries.count {
        it.outcome ==
            MigrationRunLogEntry.Outcome.SHEET_ERROR
    }
    fun errors(entries: List<MigrationRunLogEntry>): Int = entries.count {
        it.outcome ==
            MigrationRunLogEntry.Outcome.ERROR
    }
    fun pending(entries: List<MigrationRunLogEntry>): Int = entries.count {
        it.outcome ==
            MigrationRunLogEntry.Outcome.PENDING
    }
    fun skipped(entries: List<MigrationRunLogEntry>): Int = entries.count {
        it.outcome ==
            MigrationRunLogEntry.Outcome.SKIPPED
    }
}

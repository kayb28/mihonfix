package fork.core.sources

import fork.core.repair.RepairFailureReason

/**
 * Probador de estatus de fuentes (owner's idea, 2026-12-13; build order 2026-12-16):
 * the pure classification of ONE source's health probe. The app runs the probe; this
 * policy only judges its outcome, so the verdict rules are unit-testable on the JVM.
 *
 * The probe walks the two doors a source can be reached through:
 *  - the SEARCH door — the same `getSearchManga` call global search and migration
 *    make, retried up to [SEARCH_ATTEMPTS] times;
 *  - the DIRECT door — `getPopularManga`, what opening the source itself shows.
 *
 * A call counts as OK when it completes without throwing; whether it brought results
 * is irrelevant here — the probe measures the health of the DOOR, not the catalogue.
 *
 * Why the two doors (owner's device observations, 2026-12-16): several sources throw
 * errors from search/migration/Explore while the same source works when opened
 * directly, and others only fail because the search engines' parameters (waits,
 * attempts, TLS fingerprint vs a real browser) do not fit them. A source that fails
 * the search door but answers the direct one is NOT down — its search error is a
 * FALSE error, and the per-source data (attempts needed, exact failure on each door)
 * is what the web engines need to adapt per source instead of one rule for all.
 */
enum class SourceProbeStatus {
    /** The search door answered on the first attempt. */
    OK_FIRST_TRY,

    /** The search door answered, but only after retrying — the attempts count is data for the engines. */
    OK_AFTER_RETRIES,

    /** Search door failed every attempt, direct door answered: a false error, not a dead source. */
    FALSE_ERROR_BY_DOOR,

    /** Both doors failed: a real problem; each door's classified failure says which. */
    DOWN,
}

/** The verdict of one source's probe: its status plus the evidence behind it. */
data class SourceProbeVerdict(
    val status: SourceProbeStatus,
    /** Attempts the search door used (the successful one, or all of them when it never answered). */
    val searchAttempts: Int,
    /** Classified failure of the search door; null when it answered. */
    val searchFailure: RepairFailureReason?,
    /** Classified failure of the direct door; null when it answered or was never probed. */
    val directFailure: RepairFailureReason?,
)

object SourceProbePolicy {

    /** How many times the probe retries the search door before judging it. */
    const val SEARCH_ATTEMPTS: Int = 3

    /**
     * Judges one probe. [directOk] is null only when the direct door was not probed
     * (the search door answered, so there was nothing to contrast); a failed search
     * door with an unprobed direct door classifies as DOWN with a null direct
     * failure — the runner always probes the direct door after a failed search, so
     * that combination should not occur in practice.
     */
    fun classify(
        searchOk: Boolean,
        searchAttempts: Int,
        searchFailure: RepairFailureReason?,
        directOk: Boolean?,
        directFailure: RepairFailureReason?,
    ): SourceProbeVerdict {
        val status = when {
            searchOk && searchAttempts <= 1 -> SourceProbeStatus.OK_FIRST_TRY
            searchOk -> SourceProbeStatus.OK_AFTER_RETRIES
            directOk == true -> SourceProbeStatus.FALSE_ERROR_BY_DOOR
            else -> SourceProbeStatus.DOWN
        }
        return SourceProbeVerdict(
            status = status,
            searchAttempts = searchAttempts,
            searchFailure = if (searchOk) null else searchFailure,
            directFailure = if (directOk == true) null else directFailure,
        )
    }
}

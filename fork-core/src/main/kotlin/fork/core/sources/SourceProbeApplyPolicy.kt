package fork.core.sources

/**
 * Probador de estatus de fuentes: how a probe run syncs the disabled-sources set, in
 * BOTH directions — the owner's standing workflow is to re-run the probe every so
 * often and let reality update the set: what died gets disabled (so it stops taxing
 * every search) and what came back to life gets re-enabled.
 *
 * Rules, per probed source:
 *  - DOWN → disabled.
 *  - OK_FIRST_TRY / OK_AFTER_RETRIES → enabled (removed from the set when present).
 *  - FALSE_ERROR_BY_DOOR → untouched either way: the source answers through the direct
 *    door, so it stays browsable; its search-door problem is the web engines' job, not
 *    a reason to hide the source.
 * Sources that were not probed keep their current state.
 */
object SourceProbeApplyPolicy {

    /** The outcome of one sync: the new disabled set and how many sources flipped each way. */
    data class Change(
        val newDisabled: Set<String>,
        val disabledNow: Int,
        val enabledNow: Int,
    )

    fun apply(currentDisabled: Set<String>, results: Map<String, SourceProbeStatus>): Change {
        val newDisabled = currentDisabled.toMutableSet()
        var disabledNow = 0
        var enabledNow = 0
        for ((sourceId, status) in results) {
            when (status) {
                SourceProbeStatus.DOWN -> if (newDisabled.add(sourceId)) disabledNow++
                SourceProbeStatus.OK_FIRST_TRY, SourceProbeStatus.OK_AFTER_RETRIES ->
                    if (newDisabled.remove(sourceId)) enabledNow++
                SourceProbeStatus.FALSE_ERROR_BY_DOOR -> Unit
            }
        }
        return Change(newDisabled = newDisabled, disabledNow = disabledNow, enabledNow = enabledNow)
    }
}

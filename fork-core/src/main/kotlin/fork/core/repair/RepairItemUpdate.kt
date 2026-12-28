package fork.core.repair

/**
 * Medio 5: item updates by captured index overwrote the wrong item when
 * the list was filtered between capture and write, and indexOfFirst
 * returning -1 crashed retrySearch. Updates are by manga id; a missing
 * id leaves the list unchanged.
 */
object RepairItemUpdate {

    fun <T> replaceById(items: List<T>, id: Long, replacement: T, idOf: (T) -> Long): List<T> {
        val index = items.indexOfFirst { idOf(it) == id }
        if (index < 0) return items
        return items.toMutableList().also { it[index] = replacement }
    }

    /** Destination identity check for migrateOne (medio 8). */
    enum class DestinationVerdict { OK, SAME_ENTRY, EXISTING_FAVORITE }

    fun destinationVerdict(
        currentId: Long,
        currentSourceId: Long,
        currentUrl: String,
        targetLocalId: Long?,
        targetSourceId: Long,
        targetUrl: String,
        targetIsFavorite: Boolean,
    ): DestinationVerdict = when {
        targetSourceId == currentSourceId && targetUrl == currentUrl -> DestinationVerdict.SAME_ENTRY
        targetLocalId != null && targetLocalId == currentId -> DestinationVerdict.SAME_ENTRY
        targetIsFavorite && targetLocalId != null && targetLocalId != currentId ->
            DestinationVerdict.EXISTING_FAVORITE
        else -> DestinationVerdict.OK
    }
}

package fork.core.source

/**
 * AUD20-#11 (auditoría consolidada de 20 áreas, alto 11): deterministic
 * resolution of source-id collisions BETWEEN loaded extensions.
 *
 * The old registration loop in AndroidSourceManager was a plain
 * `mutableMap[source.id] = source` per extension, in load order: when two
 * extensions exposed the same source id, the last one loaded silently won,
 * and the library/migration pointed at whichever source that happened to be.
 * Nothing detected, logged or reported the collision (the only duplicate
 * check in the codebase was intra-extension, in ExtensionLoader).
 *
 * This policy is the decision the manager wires in: every loaded source
 * arrives as a [Claim] on behalf of its extension package, and [resolve]
 * picks the winner with the SAME criterion the available-extensions stub map
 * already uses in ExtensionManager — first by package name wins — so the
 * result never depends on load order. Every losing claim is returned in
 * [Resolution.collisions] so the caller can leave a log trail; a collision
 * is never a silent overwrite again.
 *
 * Pure JVM (ADR-001): no Android, no Source type — the payload is generic.
 */
object SourceIdCollisionPolicy {

    /** A loaded source claiming [sourceId] on behalf of [extensionPackage]. */
    data class Claim<T>(
        val sourceId: Long,
        val extensionPackage: String,
        val sourceName: String,
        val source: T,
    )

    /** A resolved collision: [winner] keeps the id, [shadowed] lose it. */
    data class Collision<T>(
        val sourceId: Long,
        val winner: Claim<T>,
        val shadowed: List<Claim<T>>,
    )

    data class Resolution<T>(
        /** One winning claim per source id, in first-claim order. */
        val winners: List<Claim<T>>,
        /** One entry per source id claimed by more than one extension. */
        val collisions: List<Collision<T>>,
    )

    fun <T> resolve(claims: List<Claim<T>>): Resolution<T> {
        val winners = LinkedHashMap<Long, Claim<T>>()
        val shadowed = LinkedHashMap<Long, MutableList<Claim<T>>>()
        // sortedBy is stable: within one package the first-provided claim
        // keeps the id, the same first-wins rule ExtensionLoader applies to
        // intra-extension duplicates (distinctBy id). Claims from OTHER
        // packages for an already-won id are recorded as shadowed.
        for (claim in claims.sortedBy { it.extensionPackage }) {
            val current = winners[claim.sourceId]
            if (current == null) {
                winners[claim.sourceId] = claim
            } else if (current.extensionPackage != claim.extensionPackage) {
                shadowed.getOrPut(claim.sourceId) { mutableListOf() }.add(claim)
            }
        }
        return Resolution(
            winners = winners.values.toList(),
            collisions = shadowed.map { (id, losers) ->
                Collision(sourceId = id, winner = winners.getValue(id), shadowed = losers)
            },
        )
    }
}

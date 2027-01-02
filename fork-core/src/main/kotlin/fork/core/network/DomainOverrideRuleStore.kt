package fork.core.network

/**
 * T-15.5 (PR de DomainOverrideStore, 1 de las 3 escaladas de ADR-001): the rule-SET
 * decisions of the per-source domain override — what a rule pair is (exact host plus its
 * automatic www. twin), how a rule is upserted, deleted and looked up — moved to
 * :fork-core. WHERE the rules live stays upstream-side: the port is the two functions
 * ([loadRules]/[saveRules]); core/common's DomainOverrideStore adapts them to its
 * PreferenceStore-backed JSON preference (one read + one write line), so NetworkHelper and
 * the ViewModels keep calling the same upstream class as before.
 *
 * Semantics are verbatim from the store they came from (P8 + its audit fixes P8-fix2
 * included); the fork-core tests carry the same assertions (D1/P8-fix2), driven through
 * an in-memory map port.
 */
class DomainOverrideRuleStore(
    private val loadRules: () -> Map<String, String>,
    private val saveRules: (Map<String, String>) -> Unit,
) {

    // A29-22: upsert/delete are read-modify-write; without a lock two
    // concurrent edits can overwrite each other and lose a rule.
    private val lock = Any()

    /** All active rules, keyed by fromHost (lowercase). */
    fun rules(): Map<String, String> = loadRules()

    /**
     * Create or edit the rule for [rule.fromHost]. Hosts are stored lowercase so the
     * exact match in [targetFor] is case-insensitive, like HttpUrl host normalization.
     *
     * P8-fix2 (auditoría PR #18): every rule is stored as a PAIR — the exact hosts the
     * user gave plus their automatic www. twin, because most sites serve the same
     * content with and without "www." and asking the user to hand-craft a second rule
     * they don't know they need is a trap. Exactly two entries per upsert, no recursion.
     */
    fun upsert(rule: DomainOverrideRule) {
        synchronized(lock) {
            val from = rule.fromHost.lowercase().trim()
            val to = rule.toHost.lowercase().trim()
            if (!isPublicHost(from) || !isPublicHost(to) || from == to) return
            val next = rules().toMutableMap()
            val previous = next[from]
            next[from] = to
            // The twin never overwrites an explicit rule, but moves its own
            val twin = wwwTwin(from, to)
            val ownTwin = previous?.let { wwwTwin(from, it) }
            if (twin.first !in next || next[twin.first] == ownTwin?.second) {
                next[twin.first] = twin.second
            }
            saveRules(next)
        }
    }

    /**
     * P8-fix2: the www. twin of one rule. Both directions are symmetric:
     * - bare from -> (www.from -> www.to, keeping to when it already carries www.);
     * - www. from -> (bare from -> bare to).
     */
    private fun wwwTwin(from: String, to: String): Pair<String, String> {
        val bareFrom = from.removePrefix(WWW_PREFIX)
        val bareTo = to.removePrefix(WWW_PREFIX)
        return if (from.startsWith(WWW_PREFIX) && bareFrom.isNotEmpty()) {
            // www.from -> bare.from twin (symmetric), never a "www.www." loop
            bareFrom to bareTo
        } else {
            WWW_PREFIX + from to (if (to.startsWith(WWW_PREFIX)) to else WWW_PREFIX + to)
        }
    }

    /**
     * Delete the rule for [fromHost] if present, together with its www. twin
     * (P8-fix2: one user action removes the whole pair).
     */
    fun delete(fromHost: String) {
        synchronized(lock) {
            val from = fromHost.lowercase().trim()
            val twin = if (from.startsWith(WWW_PREFIX)) {
                from.removePrefix(WWW_PREFIX)
            } else {
                WWW_PREFIX + from
            }
            saveRules(rules() - from - twin)
        }
    }

    /** The configured target host for an exact (case-insensitive) [host], or null. */
    fun targetFor(host: String): String? = rules()[host.lowercase()]

    private companion object {
        const val WWW_PREFIX = "www."
    }
}

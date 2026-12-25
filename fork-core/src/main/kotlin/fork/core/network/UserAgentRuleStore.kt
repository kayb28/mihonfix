package fork.core.network

/**
 * Pure rule-set decisions for per-source User-Agent overrides, mirroring
 * [DomainOverrideRuleStore] without the automatic www. twin: each upsert
 * creates exactly one entry keyed by lowercase host. Values are stored
 * verbatim after trimming so mixed case and JSON User-Agents stay intact.
 */
class UserAgentRuleStore(
    private val loadRules: () -> Map<String, String>,
    private val saveRules: (Map<String, String>) -> Unit,
) {

    /** All active rules, keyed by host (lowercase). */
    fun rules(): Map<String, String> = loadRules()

    /**
     * Create or edit the rule for [host]. Saving a blank [userAgent] removes
     * the rule instead of storing an empty header.
     */
    fun upsert(host: String, userAgent: String) {
        val key = host.lowercase().trim()
        val value = userAgent.trim()
        if (value.isEmpty()) {
            delete(key)
            return
        }
        saveRules(rules() + (key to value))
    }

    /** Delete the rule for [host] if present (no www. twin). */
    fun delete(host: String) {
        val key = host.lowercase().trim()
        saveRules(rules() - key)
    }

    /** The configured User-Agent for an exact (case-insensitive) [host], or null. */
    fun userAgentFor(host: String): String? =
        rules()[host.lowercase().trim()]?.takeIf { it.isNotBlank() }
}

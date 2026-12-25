package eu.kanade.tachiyomi.network

import dev.zacsweers.metro.Inject
import fork.core.network.UserAgentRuleStore
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import tachiyomi.core.common.preference.PreferenceStore

/**
 * Store of "host -> User-Agent" override rules persisted through PreferenceStore
 * as a JSON map, mirroring [DomainOverrideStore]. Rules match by exact host
 * (case-insensitive) with no automatic www. twin.
 */
class UserAgentOverrideStore @Inject constructor(
    private val preferenceStore: PreferenceStore,
) {

    private val preferences = preferenceStore.getString("user_agent_override_rules", "{}")

    private val json = Json { ignoreUnknownKeys = true }

    private val store = UserAgentRuleStore(
        loadRules = {
            runCatching { json.decodeFromString<Map<String, String>>(preferences.get()) }
                .getOrDefault(emptyMap())
        },
        saveRules = { next -> preferences.set(json.encodeToString(next)) },
    )

    /** All active rules, keyed by host (lowercase). */
    fun rules(): Map<String, String> = store.rules()

    /** Create or edit the rule for [host]. Blank [userAgent] deletes the rule. */
    fun upsert(host: String, userAgent: String) = store.upsert(host, userAgent)

    /** Delete the rule for [host] if present. */
    fun delete(host: String) = store.delete(host)

    /** The configured User-Agent for an exact (case-insensitive) [host], or null. */
    fun userAgentFor(host: String): String? = store.userAgentFor(host)
}

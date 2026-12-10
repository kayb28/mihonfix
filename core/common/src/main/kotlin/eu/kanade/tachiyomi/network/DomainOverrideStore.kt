package eu.kanade.tachiyomi.network

import dev.zacsweers.metro.Inject
import fork.core.network.DomainOverrideRule
import fork.core.network.DomainOverrideRuleStore
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import tachiyomi.core.common.preference.PreferenceStore

/**
 * D1: store of "from_host -> to_host" domain override rules (PROMPT 8), persisted through
 * PreferenceStore as a JSON map. Rules match by EXACT host, so each extension's site host
 * is naturally scoped per source — no source ID needs to enter the request chain.
 *
 * T-15.10 pilot: the rule VALIDATION (D4) and the rewrite DECISIONS (D2-D7) moved to
 * :fork-core (`fork.core.network.DomainOverrideRule/Helper`) — pure JVM, tested there.
 * T-15.5 (DomainOverrideStore migration): the rule-SET decisions moved to :fork-core too
 * (`fork.core.network.DomainOverrideRuleStore` — upsert/delete/twin/lookup, same
 * P8-fix2 semantics, tested there through a map port); THIS file keeps WHERE the rules
 * are stored: the PreferenceStore-backed JSON preference, adapted to the rule store's
 * port (one read + one write). The public API is unchanged, so NetworkHelper and the
 * ViewModels keep calling it exactly as before.
 */
class DomainOverrideStore @Inject constructor(
    private val preferenceStore: PreferenceStore,
) {

    private val preferences = preferenceStore.getString("domain_override_rules", "{}")

    private val json = Json { ignoreUnknownKeys = true }

    private val store = DomainOverrideRuleStore(
        loadRules = {
            runCatching { json.decodeFromString<Map<String, String>>(preferences.get()) }
                .getOrDefault(emptyMap())
        },
        saveRules = { next -> preferences.set(json.encodeToString(next)) },
    )

    /** All active rules, keyed by fromHost (lowercase). */
    fun rules(): Map<String, String> = store.rules()

    /** Create or edit the rule for [rule.fromHost], with its automatic www. twin. */
    fun upsert(rule: DomainOverrideRule) = store.upsert(rule)

    /** Delete the rule for [fromHost] if present, together with its www. twin. */
    fun delete(fromHost: String) = store.delete(fromHost)

    /** The configured target host for an exact (case-insensitive) [host], or null. */
    fun targetFor(host: String): String? = store.targetFor(host)
}

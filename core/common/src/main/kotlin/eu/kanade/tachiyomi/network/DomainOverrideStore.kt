package eu.kanade.tachiyomi.network

import dev.zacsweers.metro.Inject
import fork.core.network.DomainOverrideRule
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
 * This file keeps WHERE the rules are stored; NetworkHelper wires the store's
 * `targetFor` into the helper's lookup port (one adapter line).
 */
class DomainOverrideStore @Inject constructor(
    private val preferenceStore: PreferenceStore,
) {

    private val preferences = preferenceStore.getString("domain_override_rules", "{}")

    private val json = Json { ignoreUnknownKeys = true }

    /** All active rules, keyed by fromHost (lowercase). */
    fun rules(): Map<String, String> = runCatching {
        json.decodeFromString<Map<String, String>>(preferences.get())
    }.getOrDefault(emptyMap())

    /**
     * Create or edit the rule for [rule.fromHost]. Hosts are stored lowercase so the
     * exact match in [targetFor] is case-insensitive, like HttpUrl host normalization.
     */
    fun upsert(rule: DomainOverrideRule) {
        val next = rules() + (rule.fromHost.lowercase() to rule.toHost.lowercase())
        preferences.set(json.encodeToString(next))
    }

    /** Delete the rule for [fromHost] if present. */
    fun delete(fromHost: String) {
        val next = rules() - fromHost.lowercase()
        preferences.set(json.encodeToString(next))
    }

    /** The configured target host for an exact (case-insensitive) [host], or null. */
    fun targetFor(host: String): String? = rules()[host.lowercase()]
}

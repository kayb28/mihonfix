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
     *
     * P8-fix2 (auditoría PR #18): every rule is stored as a PAIR — the exact hosts the
     * user gave plus their automatic www. twin, because most sites serve the same
     * content with and without "www." and asking the user to hand-craft a second rule
     * they don't know they need is a trap. Exactly two entries per upsert, no recursion.
     */
    fun upsert(rule: DomainOverrideRule) {
        val from = rule.fromHost.lowercase().trim()
        val to = rule.toHost.lowercase().trim()
        val next = rules() + (from to to) + wwwTwin(from, to)
        preferences.set(json.encodeToString(next))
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
        val from = fromHost.lowercase().trim()
        val twin = if (from.startsWith(WWW_PREFIX)) {
            from.removePrefix(WWW_PREFIX)
        } else {
            WWW_PREFIX + from
        }
        val next = rules() - from - twin
        preferences.set(json.encodeToString(next))
    }

    /** The configured target host for an exact (case-insensitive) [host], or null. */
    fun targetFor(host: String): String? = rules()[host.lowercase()]

    private companion object {
        const val WWW_PREFIX = "www."
    }
}

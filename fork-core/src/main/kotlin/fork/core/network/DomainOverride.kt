package fork.core.network

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request

// T-15.10 pilot (PROMPT 15): the fork's domain-override DECISIONS, moved to :fork-core —
// pure JVM, no Android, testable without a device. Semantics are verbatim from the
// core/common implementation they came from (P8 + its audit fixes D4/D6/D7 included);
// the only structural change is the dependency inversion of DomainOverrideHelper: it
// takes the rule lookup as a function instead of the Android-side store, so this module
// owns WHAT the fork decides while core/common keeps WHERE it is stored. The measured
// motivation and the migration plan live in docs/ADR-001-aislamiento-fork-core.md.

/**
 * A single "old host -> new host" rule plus the D4 input validation verdicts.
 */
data class DomainOverrideRule(
    val fromHost: String,
    val toHost: String,
) {
    companion object {

        /**
         * D4: validate the URL the user pasted in the "Editar dominio" dialog against the
         * source's current host. Accepted input is reduced to its host (the rule rewrites
         * hosts, not paths). Rejected input carries a visible reason for the dialog;
         * nothing ever reaches the request pipeline unvalidated.
         */
        fun validate(input: String, currentHost: String): Validation {
            val trimmed = input.trim()
            // Only a bare host ("new.example") gets the https:// prefix; anything with a
            // scheme ("ftp://…", "file://…") must parse AS IS or be rejected — prefixing
            // would smuggle non-http schemes in as bogus hosts (okhttp parses
            // "https://ftp://x" as host "ftp").
            val looksBare = trimmed.substringBefore('/').substringBefore('?').substringBefore('#').let {
                !it.contains(':') && it.isNotEmpty()
            }
            val url = runCatching { trimmed.toHttpUrl() }.getOrNull()
                ?: runCatching { "https://$trimmed".toHttpUrl().takeIf { looksBare } }.getOrNull()
                ?: return Invalid.Rejected()
            if (url.scheme != "https" && url.scheme != "http") return Invalid.Rejected()
            val host = url.host.lowercase()
            if (host == currentHost.lowercase() || host == "www." + currentHost.lowercase()) {
                return Invalid.SameHost(host)
            }
            return Valid(toHost = host)
        }
    }

    /** D4 verdict: either a valid rule target, or a rejection with a user-visible reason. */
    sealed interface Validation
    data class Valid(val toHost: String) : Validation
    sealed interface Invalid : Validation {
        /** The input is not an http/https URL (or not a URL at all). */
        data class Rejected(val reasonKey: String = "invalid_url") : Invalid

        /** The new host equals the current host — nothing would change. */
        data class SameHost(val host: String) : Invalid
    }
}

/**
 * D2-D5: the ONE rewrite implementation shared by the OkHttp path and the WebView fallback
 * path (PROMPT 8 audited fact: both share the network layer, so the helper must be single).
 *
 * newBuilder().host() keeps scheme choice, port, path, query and fragment — the request is only
 * re-pointed at the new host, exactly what a site that moved domains needs. The rules come
 * from [targetFor] (core/common's store adapts to this port): D7 single application holds
 * because this call fires only when `from` IS the source of a rule; the rewrite lands on
 * `target` and is never re-evaluated here, so chained rules cannot ping-pong.
 */
class DomainOverrideHelper(private val targetFor: (String) -> String?) {

    /**
     * D2: rewrite [url] if its host has a rule, keeping scheme choice, port, path, query and
     * fragment. Returns null when nothing matches (D5: the caller keeps the input as-is).
     * D6: [onRewrite] is invoked once per actual rewrite with the log line.
     */
    fun rewriteUrl(
        url: HttpUrl,
        onRewrite: (String) -> Unit = {},
    ): HttpUrl? {
        val from = url.host
        val target = targetFor(from) ?: return null
        val rewritten = url.newBuilder().host(target).build()
        // D6: one log line per actual rewrite, feeding the problem-source reports.
        onRewrite("domain override $from -> $target")
        return rewritten
    }

    /**
     * D2: request-level rewrite (method, headers and body are preserved untouched);
     * returns the SAME instance when no rule matches (D5).
     */
    fun rewriteRequest(request: Request): Request {
        val rewritten = rewriteUrl(request.url) ?: return request
        return request.newBuilder().url(rewritten).build()
    }
}

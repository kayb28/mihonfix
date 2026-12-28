package fork.core.source

/** F-2 (audit F alto 7): late async resolution only lands on its own dialog. */
object DialogIdentity {
    fun shouldApply(currentSourceId: Long?, resolvedForSourceId: Long): Boolean =
        currentSourceId != null && currentSourceId == resolvedForSourceId

    // FIJO-248: legitimate hosts include underscores in labels, IDN
    // unicode, a trailing root dot and single-label intranet names.
    private val HOST = Regex("^[\\p{L}0-9]([\\p{L}0-9._-]*[\\p{L}0-9])?$")
    fun isValidHost(host: String): Boolean {
        val h = host.trim().lowercase().removeSuffix(".")
        // FIJO-248-02: bracketed or bare IPv6 literals are valid hosts.
        val ipv6 = h.removeSurrounding("[", "]")
        if (':' in ipv6) {
            return ipv6.all { it in "0123456789abcdef:." } && ipv6.count { it == ':' } >= 2
        }
        return h.isNotEmpty() && h.length <= 253 && HOST.matches(h) && ".." !in h &&
            h.split('.').all { it.isNotEmpty() && it.length <= 63 }
    }
}

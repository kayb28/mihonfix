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
            if (!ipv6.all { it in "0123456789abcdef:." }) return false
            if (":::" in ipv6 || ipv6.count { it == ':' } < 2) return false
            val halves = ipv6.split("::")
            if (halves.size > 2) return false
            val groups = halves.flatMap { half -> if (half.isEmpty()) emptyList() else half.split(':') }
            // Embedded IPv4 counts as two groups and is only valid last.
            val effective = groups.sumOf { if ('.' in it) 2 else 1 }
            if (effective > 8) return false
            if (halves.size == 2 && effective > 7) return false
            if (halves.size == 1 && effective != 8) return false
            return groups.withIndex().all { (index, group) ->
                if ('.' in group) {
                    if (index != groups.lastIndex) return@all false
                    val octets = group.split('.')
                    octets.size == 4 &&
                        octets.all { it.isNotEmpty() && it.all(Char::isDigit) && it.toIntOrNull() in 0..255 }
                } else {
                    group.length in 1..4
                }
            }
        }
        return h.isNotEmpty() && h.length <= 253 && HOST.matches(h) && ".." !in h &&
            h.split('.').all { it.isNotEmpty() && it.length <= 63 }
    }
}

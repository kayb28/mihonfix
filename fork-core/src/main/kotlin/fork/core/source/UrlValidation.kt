package fork.core.source

/** F-4 (audit F alto 6): remote store URLs are only opened when http(s) with a host. */
object UrlValidation {
    fun isOpenableHttpUrl(url: String?): Boolean {
        if (url.isNullOrBlank() || url.any { it.isWhitespace() }) return false
        val lower = url.lowercase()
        val rest = when {
            lower.startsWith("https://") -> url.substring(8)
            lower.startsWith("http://") -> url.substring(7)
            else -> return false
        }
        val authority = rest.substringBefore('/').substringBefore('?').substringBefore('#')
            .substringAfterLast('@')
        // FIJO-248-03: bracketed IPv6 authority, optional port after ']'.
        if (authority.startsWith("[") && ']' !in authority) return false
        val host = if (authority.startsWith("[")) {
            authority.substringBefore(']') + "]"
        } else {
            authority.substringBefore(':')
        }
        val portPart = if (authority.startsWith("[")) {
            authority.substringAfter(']', "")
        } else if (':' in authority) {
            ":" + authority.substringAfter(':')
        } else {
            ""
        }
        val portOk = when {
            portPart.isEmpty() -> true
            portPart.startsWith(":") -> portPart.drop(1).let {
                it.isNotEmpty() && it.all(Char::isDigit) &&
                    it.toIntOrNull() in 1..65535
            }
            else -> false
        }
        return portOk && (DialogIdentity.isValidHost(host) || host == "localhost")
    }

    /** Stable list key: type + identity, never hashCode/name alone. */
    fun stableKey(kind: String, identity: String): String = "$kind:$identity"
}

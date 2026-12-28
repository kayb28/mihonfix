package fork.core.source

/** F-2 (audit F alto 7): late async resolution only lands on its own dialog. */
object DialogIdentity {
    fun shouldApply(currentSourceId: Long?, resolvedForSourceId: Long): Boolean =
        currentSourceId != null && currentSourceId == resolvedForSourceId

    private val HOST = Regex("^[a-z0-9]([a-z0-9.-]*[a-z0-9])?$")
    fun isValidHost(host: String): Boolean {
        val h = host.trim().lowercase()
        return h.isNotEmpty() && h.length <= 253 && '.' in h && HOST.matches(h) && ".." !in h
    }
}

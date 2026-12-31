package fork.core.source

/** F-6 (audit F medios 11, 12): health classification/prune and preference sanitizing. */
object HealthClassification {
    enum class Kind { AVAILABLE, NETWORK_ERROR, NEEDS_VERIFICATION, SOURCE_ERROR }
    fun classify(httpCode: Int?, notInstalled: Boolean, network: Boolean): Kind = when {
        notInstalled -> Kind.SOURCE_ERROR
        httpCode == 401 || httpCode == 403 -> Kind.NEEDS_VERIFICATION
        httpCode == 429 || httpCode == 408 || (httpCode != null && httpCode in 500..599) -> Kind.NETWORK_ERROR
        httpCode != null && httpCode in 200..399 -> Kind.AVAILABLE
        httpCode != null -> Kind.SOURCE_ERROR
        network -> Kind.NETWORK_ERROR
        else -> Kind.SOURCE_ERROR
    }

    /** Keep newest [cap] records not older than [maxAgeMs]. */
    fun <T> prune(
        items: List<T>,
        checkedAt: (T) -> Long,
        now: Long,
        cap: Int = 500,
        maxAgeMs: Long = 90L * 24 * 3600 *
            1000,
    ): List<T> =
        // FIJO-248: future-dated records are corrupt, not fresh.
        items.filter {
            val at = checkedAt(it)
            at <= now && at >= now - maxAgeMs.coerceAtLeast(0)
        }
            .sortedByDescending(checkedAt)
            .take(cap.coerceAtLeast(0))

    /** Cause chain with cycle guard. */
    fun causeChain(error: Throwable, limit: Int = 32): List<Throwable> {
        val out = mutableListOf<Throwable>()
        val seen = mutableSetOf<Throwable>()
        var cur: Throwable? = error
        while (cur != null && out.size < limit && seen.add(cur)) {
            out += cur
            cur = cur.cause
        }
        return out
    }
}

object PreferenceSanitize {
    fun percent(value: Int): Int = value.coerceIn(0, 100)
    fun positiveCap(value: Int, cap: Int): Int = value.coerceIn(0, cap.coerceAtLeast(0))
}

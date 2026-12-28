package fork.core.source

import java.util.concurrent.atomic.AtomicBoolean

/** F-1 (audit F altos 1,2,4): probe run gate, dedupe and apply guard. */
class ProbeRunGate {
    private val running = AtomicBoolean(false)
    fun tryAcquire(): Boolean = running.compareAndSet(false, true)
    fun release() {
        running.set(false)
    }
    val isRunning: Boolean get() = running.get()
}

object ProbeApplyGuard {
    /** Dedupe by sourceId keeping first; conflicting duplicates are dropped as ambiguous. */
    fun <T> dedupe(ids: List<Long>, verdicts: List<T>): Map<Long, T> {
        val seen = mutableMapOf<Long, T>()
        val ambiguous = mutableSetOf<Long>()
        ids.zip(verdicts).forEach { (id, v) ->
            val prev = seen[id]
            if (prev == null) {
                seen[id] = v
            } else if (prev != v) {
                ambiguous += id
            }
        }
        return seen - ambiguous
    }
    fun isPartial(done: Int, total: Int, stopped: Boolean): Boolean =
        stopped || (total > 0 && done < total)
    fun mayApply(partial: Boolean, confirmedPartial: Boolean): Boolean =
        !partial || confirmedPartial
}

package fork.core.search

import kotlinx.coroutines.CancellationException

/**
 * The single failure boundary for per-source search (audit A, item 10).
 * Before: SearchViewModel caught only Exception, so an extension Error
 * escaped and cancelled sibling sources; SourceSearchIsolationPolicy
 * caught Throwable, swallowing even OutOfMemoryError. One rule now:
 * cancellation and grave VM errors always propagate; every other
 * failure of one source is confined to that source.
 */
object SearchFailureBoundary {

    enum class Verdict { RETHROW, CONFINED }

    fun classify(error: Throwable): Verdict = when (error) {
        is CancellationException -> Verdict.RETHROW
        is VirtualMachineError -> Verdict.RETHROW
        is ThreadDeath -> Verdict.RETHROW
        else -> Verdict.CONFINED
    }

    fun shouldRethrow(error: Throwable): Boolean =
        classify(error) == Verdict.RETHROW
}

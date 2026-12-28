package fork.core.source

import kotlinx.coroutines.CancellationException

/**
 * FIJO-248-02: which failures of extension filter code are confined.
 * Cancellation and grave VM errors propagate; a stale extension's
 * linkage error and ordinary exceptions are confined as source failure.
 */
object FilterFailurePolicy {
    fun shouldConfine(error: Throwable): Boolean = when (error) {
        is CancellationException -> false
        is LinkageError -> true
        is Error -> false
        else -> true
    }
}

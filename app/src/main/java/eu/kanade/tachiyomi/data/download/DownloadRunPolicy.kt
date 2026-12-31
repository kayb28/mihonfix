package eu.kanade.tachiyomi.data.download

/**
 * Pure ownership of a downloader run. Several workers can exist briefly when
 * WorkManager replaces one with another; only the latest claimant may stop
 * the run, so a replaced worker finishing late cannot stop its replacement.
 */
class DownloadRunOwnership {

    private var nextToken = 0L
    private var currentToken: Long? = null

    /** Claims the run for a new owner, invalidating every previous claim. */
    @Synchronized
    fun claim(): Long {
        val token = ++nextToken
        currentToken = token
        return token
    }

    /** True when [token] is still the latest claim. */
    @Synchronized
    fun isCurrent(token: Long): Boolean = currentToken == token

    /** Drops the current claim, e.g. when the user pauses or stops. */
    @Synchronized
    fun invalidate() {
        currentToken = null
    }
}

object DownloadRunPolicy {

    /** Chapters still waiting to run; finished or errored ones do not restart a drained run. */
    fun hasQueuedDownloads(statusValues: List<Int>, queueValue: Int): Boolean =
        statusValues.any { it == queueValue }
}

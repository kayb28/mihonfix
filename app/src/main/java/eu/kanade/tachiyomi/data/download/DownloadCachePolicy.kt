package eu.kanade.tachiyomi.data.download

/**
 * Pure decisions for the download index: when to rescan, and whether a stored
 * index may be trusted.
 */
object DownloadCachePolicy {

    /**
     * A rescan is due when the last successful scan is older than the renew
     * interval and the last attempt (successful or not) is older than the
     * failure backoff, so a failing scan is not retried on every query.
     */
    fun shouldRenew(now: Long, lastRenew: Long, lastAttempt: Long, renewInterval: Long, failureBackoff: Long): Boolean {
        if (lastRenew != 0L && now - lastRenew < renewInterval) return false
        if (lastAttempt != 0L && now - lastAttempt < failureBackoff) return false
        return true
    }

    /**
     * The stored index is only as fresh as the scan that produced it. Its
     * recorded scan time counts only when it was scanned from the current
     * downloads root and is not from the future; otherwise the index is
     * stale on arrival and a rescan is due immediately.
     */
    fun storedLastRenew(recordedAt: Long, recordedRoot: String?, currentRoot: String?, now: Long): Long {
        if (recordedAt <= 0 || recordedAt > now) return 0L
        if (recordedRoot == null || currentRoot == null || recordedRoot != currentRoot) return 0L
        return recordedAt
    }

    /** Parses the sidecar recording a scan: "<epoch millis>\n<root uri>". */
    fun parseScanRecord(text: String): Pair<Long, String?>? {
        val lines = text.lineSequence().iterator()
        if (!lines.hasNext()) return null
        val at = lines.next().trim().toLongOrNull() ?: return null
        val root = if (lines.hasNext()) lines.next().trim().ifEmpty { null } else null
        return at to root
    }

    fun scanRecord(at: Long, root: String?): String = "$at\n${root.orEmpty()}"
}

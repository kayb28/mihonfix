package tachiyomi.domain.download.service

/**
 * Pure sanitising of download preference values. Preferences can hold values
 * outside the ranges the settings UI offers (backups, older versions, manual
 * edits); consumers must never see a value that stalls the queue, throws, or
 * deletes the wrong chapter.
 */
object DownloadPreferencePolicy {

    /** Settings UI range for concurrent sources. */
    fun parallelSourceLimit(value: Int): Int = value.coerceIn(1, 10)

    /** Settings UI range for concurrent pages per source. */
    fun parallelPageLimit(value: Int): Int = value.coerceIn(1, 15)

    /**
     * -1 disables removal after reading, 0..4 are the offered slots. Anything
     * else disables it: a corrupt negative would otherwise delete a future
     * chapter, and a large positive is not a slot the user picked.
     */
    fun removeAfterReadSlots(value: Int): Int = if (value in -1..4) value else -1

    /** Offered values are 0, 2, 3, 5 and 10; clamp into that span. */
    fun autoDownloadWhileReading(value: Int): Int = value.coerceIn(0, 10)

    /** Category ids stored as strings; non-numeric or negative entries are dropped. */
    fun categoryIds(values: Set<String>): List<Long> =
        values.mapNotNull { it.toLongOrNull() }.filter { it >= 0 }
}

package eu.kanade.tachiyomi.data.library

/** The truthful verdict of a manual library update start (T-X8, PROMPT 14). */
sealed interface StartResult {
    data object Started : StartResult

    /** A manual update already exists (RUNNING, ENQUEUED or BLOCKED): not started. */
    data object AlreadyRunning : StartResult

    /** Nothing to update: nothing was scheduled. */
    data object EmptyScope : StartResult
}

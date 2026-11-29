package eu.kanade.tachiyomi.data.library

import tachiyomi.core.common.preference.TriState
import tachiyomi.domain.manga.model.applyFilter

/**
 * T-D (PROMPT 12): the «Actualizar biblioteca según filtros» scope. It mirrors the library
 * screen's own filters (downloaded / unread / started / bookmarked / completed /
 * update-error, TriState semantics) and deliberately does NOT depend on categories — many
 * titles have none. The library list is favorites-only by construction (getLibraryManga).
 *
 * GREEN state (T-D): the scope applies the filters with the screen's TriState semantics;
 * an empty match yields an empty list so the caller can show a clear message.
 */
data class LibraryUpdateFilters(
    val downloaded: TriState = TriState.DISABLED,
    val unread: TriState = TriState.DISABLED,
    val started: TriState = TriState.DISABLED,
    val bookmarked: TriState = TriState.DISABLED,
    val completed: TriState = TriState.DISABLED,
    val updateError: TriState = TriState.DISABLED,
)

object LibraryUpdateScope {

    /**
     * The only per-title facts the scope needs, flattened from LibraryManga so the
     * decision stays pure (no DB, no Manga model in tests).
     */
    data class Entry(
        val id: Long,
        val isDownloaded: Boolean,
        val unreadCount: Long,
        val hasStarted: Boolean,
        val hasBookmarks: Boolean,
        val isCompleted: Boolean,
    )

    /** GREEN T-D: exact same TriState semantics as the library screen (applyFilter). */
    fun ids(
        library: List<Entry>,
        filters: LibraryUpdateFilters,
        errorMangaIds: Set<Long> = emptySet(),
    ): List<Long> = library.asSequence()
        .filter { entry ->
            applyFilter(filters.downloaded) { entry.isDownloaded } &&
                applyFilter(filters.unread) { entry.unreadCount > 0 } &&
                applyFilter(filters.started) { entry.hasStarted } &&
                applyFilter(filters.bookmarked) { entry.hasBookmarks } &&
                applyFilter(filters.completed) { entry.isCompleted } &&
                applyFilter(filters.updateError) { entry.id in errorMangaIds }
        }
        .map { it.id }
        .toList()
}

// ---------------------------------------------------- T-X7 (PROMPT 14)

/**
 * T-X7: how the explicit scope travels to [LibraryUpdateWorker]. WorkManager's `Data`
 * has a hard 10 KB limit: serializing the WorkSpec with a large `LongArray` of ids
 * throws `IllegalStateException` at enqueue time — at 8 bytes per id the ceiling is
 * ~1.270 titles, exactly the large-library case this action targets.
 */
enum class ScopeTransportKind {
    /** The ids go inside the WorkManager `inputData` (small scopes only). */
    DATA,

    /** The ids are persisted to a cacheDir file; only the path travels in `Data`. */
    CACHE_FILE,
}

object ScopeTransport {

    /** WorkManager `Data` hard limit: 10 KB serialized WorkSpec payload. */
    const val WORK_DATA_MAX_BYTES = 10_240

    /** Serialized LongArray: 8 bytes per manga id. */
    const val BYTES_PER_ID = 8

    /**
     * RED state: this seam encodes the CURRENT behavior of
     * `LibraryUpdateWorker.startNow(workManager, mangaIds)` — the ids ALWAYS go inside
     * `Data`, with no size check, so a scope bigger than the 10 KB limit crashes the
     * enqueue with an `IllegalStateException`.
     */
    fun transportFor(ids: List<Long>): ScopeTransportKind =
        if (ids.size * BYTES_PER_ID <= WORK_DATA_MAX_BYTES) {
            ScopeTransportKind.DATA
        } else {
            ScopeTransportKind.CACHE_FILE
        }
}

/**
 * T-X8: what `LibraryUpdateWorker.startNow` must do, as a pure decision. The old check
 * (`workManager.isRunning(TAG)`) only saw RUNNING, so a manual work ENQUEUED (waiting
 * for network) silently discarded the new request while the snackbar claimed the new
 * scope was started.
 */
enum class StartDecision {
    /** Enqueue the manual work. */
    START,

    /** A manual update already exists (RUNNING, ENQUEUED or BLOCKED): do not enqueue. */
    ALREADY_RUNNING,

    /** Nothing to update: do not enqueue. */
    EMPTY_SCOPE,
}

object ManualStart {

    /**
     * RED state: this seam encodes the CURRENT behavior — the decision only looks at a
     * plain RUNNING flag and IGNORES [enqueuedOrBlocked], so a queued (ENQUEUED/BLOCKED)
     * manual work still lets the caller enqueue with ExistingWorkPolicy.KEEP, silently
     * discarding the new scope.
     */
    fun decide(scopeSize: Int, running: Boolean, enqueuedOrBlocked: Boolean): StartDecision =
        when {
            scopeSize <= 0 -> StartDecision.EMPTY_SCOPE
            running -> StartDecision.ALREADY_RUNNING
            else -> StartDecision.START
        }
}

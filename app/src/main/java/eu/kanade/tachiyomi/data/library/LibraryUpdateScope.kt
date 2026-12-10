package eu.kanade.tachiyomi.data.library

import eu.kanade.tachiyomi.source.model.SManga
import tachiyomi.core.common.preference.TriState
import tachiyomi.domain.library.model.LibraryManga
import tachiyomi.domain.library.service.LibraryPreferences.Companion.MANGA_HAS_UNREAD
import tachiyomi.domain.library.service.LibraryPreferences.Companion.MANGA_NON_COMPLETED
import tachiyomi.domain.manga.model.applyFilter
import tachiyomi.source.local.isLocal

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
) {

    /** True when at least one of the six view filters is set (IS or NOT). */
    val hasActiveFilter: Boolean
        get() = downloaded != TriState.DISABLED ||
            unread != TriState.DISABLED ||
            started != TriState.DISABLED ||
            bookmarked != TriState.DISABLED ||
            completed != TriState.DISABLED ||
            updateError != TriState.DISABLED
}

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

    /**
     * Builds the pure [Entry] list from the library + download counts, mirroring the
     * library screen: a title counts as downloaded when it is local or has any
     * downloaded chapter. Shared by the manual scope (LibraryViewModel) and the
     * automatic scope (LibraryUpdateWorker) so both read the screen's facts the
     * same way and cannot drift apart.
     */
    fun entries(
        libraryManga: List<LibraryManga>,
        downloadCounts: Map<Long, Int>,
    ): List<Entry> = libraryManga.map { lm ->
        Entry(
            id = lm.id,
            isDownloaded = lm.manga.isLocal() || (downloadCounts[lm.id] ?: 0) > 0,
            unreadCount = lm.unreadCount,
            hasStarted = lm.hasStarted,
            hasBookmarks = lm.hasBookmarks,
            isCompleted = lm.manga.status == SManga.COMPLETED.toLong(),
        )
    }

    /**
     * Automatic pass scope (camino 2 — the automatic update respects the library
     * view filters): `null` when no view filter is active, so the pass stays a
     * FULL pass bit for bit as today; otherwise the ids matching the filters,
     * possibly empty when nothing matches.
     */
    fun autoScope(
        library: List<Entry>,
        filters: LibraryUpdateFilters,
        errorMangaIds: Set<Long> = emptySet(),
    ): List<Long>? = if (!filters.hasActiveFilter) null else ids(library, filters, errorMangaIds)

    /**
     * Names of the active view filters for display (settings indicator + progress
     * notification), in library-screen order. ENABLED_IS shows the plain label;
     * ENABLED_NOT shows «Except <label>» (via [except]) so a negated filter can
     * never read as its opposite. Labels come from the caller, already localized.
     */
    fun activeFilterLabels(
        filters: LibraryUpdateFilters,
        labels: LibraryFilterLabels,
        except: (String) -> String,
    ): List<String> = listOf(
        filters.downloaded to labels.downloaded,
        filters.unread to labels.unread,
        filters.started to labels.started,
        filters.bookmarked to labels.bookmarked,
        filters.completed to labels.completed,
        filters.updateError to labels.updateError,
    ).mapNotNull { (state, label) ->
        when (state) {
            TriState.DISABLED -> null
            TriState.ENABLED_IS -> label
            TriState.ENABLED_NOT -> except(label)
        }
    }

    /**
     * Empty-pass warning (APARTE PR #98, forma 1 aprobada por el usuario): the
     * «Actualizaciones inteligentes» restrictions apply ON TOP of the automatic
     * filter scope, and some filter/restriction pairs leave the pass EMPTY by
     * construction — the filter selects exactly the set the restriction drops —
     * so the automatic update updates nothing and nobody is told.
     *
     * Derived from the worker's per-title predicates
     * ([LibraryUpdateWorker.addMangaToQueue]): MANGA_NON_COMPLETED drops every
     * completed title, MANGA_HAS_UNREAD drops every title with unread chapters.
     * A pair empties the pass only when the filter forces every in-scope title
     * to satisfy the restriction's drop condition:
     * - completed ENABLED_IS + MANGA_NON_COMPLETED
     * - unread ENABLED_IS + MANGA_HAS_UNREAD
     * MANGA_NON_READ cannot empty by construction: the worker only skips a
     * not-started title when it already has chapters (totalChapters > 0), so a
     * started-NOT scope still keeps the chapterless ones.
     * MANGA_OUTSIDE_RELEASE_PERIOD depends on each title's nextUpdate, and the
     * category rules on library contents — neither can empty the pass by
     * construction from preferences alone, so they are not detected here.
     *
     * Returns the offending restriction keys (in settings-entry order), empty
     * when the pass cannot be empty by construction. Only meaningful when a
     * filter is active; without one the pass is the full library.
     */
    fun emptyPassRestrictions(
        filters: LibraryUpdateFilters,
        restrictions: Set<String>,
    ): List<String> {
        if (!filters.hasActiveFilter) return emptyList()
        return buildList {
            if (filters.unread == TriState.ENABLED_IS && MANGA_HAS_UNREAD in restrictions) {
                add(MANGA_HAS_UNREAD)
            }
            if (filters.completed == TriState.ENABLED_IS && MANGA_NON_COMPLETED in restrictions) {
                add(MANGA_NON_COMPLETED)
            }
        }
    }
}

/**
 * The six filter labels, already localized, in library-screen order. The caller
 * resolves them (Compose `stringResource` in settings, `Context` resources in
 * the worker) so the decision above stays pure.
 */
data class LibraryFilterLabels(
    val downloaded: String,
    val unread: String,
    val started: String,
    val bookmarked: String,
    val completed: String,
    val updateError: String,
)

// ---------------------------------------------------- T-X7 (PROMPT 14)

/**
 * T-X7: how the explicit scope travels to [LibraryUpdateWorker]. WorkManager's `Data`
 * has a hard 10 KB limit: serializing the WorkSpec with a large `LongArray` of ids
 * throws `IllegalStateException` at enqueue time — at 8 bytes per id plus the
 * serialization overhead the ceiling is ~1.2xx titles, exactly the large-library case
 * this action targets.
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
     * T-X7 fix (auditoría de la orden del 2026-12-02): the serialized payload is MORE
     * than the ids alone — the key ("manga_ids" via writeUTF ≈ 11 B), the type byte and
     * the 4-byte count push a 1280-id batch (10240 B of ids, the OLD boundary) PAST the
     * real limit, and `Data` throws `IllegalStateException` at enqueue time — exactly
     * the large-library crash this transport exists to prevent. A conservative
     * overhead reserve keeps the boundary safely below the real cliff (~1278 ids).
     */
    const val SERIALIZATION_OVERHEAD_BYTES = 512

    /**
     * T-X7 (verde): a batch whose serialized LongArray exceeds the 10 KB limit travels
     * as a cacheDir file; only smaller batches go inside Data.
     */
    fun transportFor(ids: List<Long>): ScopeTransportKind =
        if (ids.size * BYTES_PER_ID + SERIALIZATION_OVERHEAD_BYTES <= WORK_DATA_MAX_BYTES) {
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
     * T-X8 (verde): the start decision. ENQUEUED/BLOCKED also counts — with
     * ExistingWorkPolicy.KEEP the new request would otherwise be silently discarded,
     * while the snackbar claimed the new scope was started.
     */
    fun decide(scopeSize: Int, running: Boolean, enqueuedOrBlocked: Boolean): StartDecision =
        when {
            scopeSize <= 0 -> StartDecision.EMPTY_SCOPE
            running || enqueuedOrBlocked -> StartDecision.ALREADY_RUNNING
            else -> StartDecision.START
        }
}

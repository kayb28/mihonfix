package fork.core.library

/*
 * T-15.5 (PR de LibraryUpdateScope, 1 de las 3 escaladas de ADR-001): the
 * «Actualizar biblioteca según filtros» decisions, moved to :fork-core as a pure JVM
 * policy. Upstream's [tachiyomi.core.common.preference.TriState] and
 * [tachiyomi.domain.manga.model.applyFilter] live in non-pure modules, so the seam is
 * [FilterTriState] — same constants, same semantics, mirrored one to one; the app-side
 * file (eu.kanade.tachiyomi.data.library.LibraryUpdateScope) maps upstream TriState into
 * it and keeps the entries() flattening that reads domain models. Behavior is unchanged:
 * the pure tests moved with the policy (only the TriState spelling changed), and the
 * app-side keeps the adapter tests (mapping + domain flattening).
 */

/**
 * The seam of upstream's TriState (tachiyomi.core.common.preference.TriState): the
 * three filter states the library screen uses, mirrored here so the decisions below
 * compile and test on plain JVM. The app adapter maps upstream TriState into this
 * enum field by field.
 */
enum class FilterTriState {
    DISABLED,
    ENABLED_IS,
    ENABLED_NOT,
}

/**
 * The seam of upstream's applyFilter (tachiyomi.domain.manga.model.applyFilter):
 * DISABLED lets everything through, ENABLED_IS keeps the matches, ENABLED_NOT keeps
 * the NON-matches. Verbatim semantics — the scope must read exactly like the screen.
 */
inline fun applyFilter(filter: FilterTriState, predicate: () -> Boolean): Boolean = when (filter) {
    FilterTriState.DISABLED -> true
    FilterTriState.ENABLED_IS -> predicate()
    FilterTriState.ENABLED_NOT -> !predicate()
}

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
    val downloaded: FilterTriState = FilterTriState.DISABLED,
    val unread: FilterTriState = FilterTriState.DISABLED,
    val started: FilterTriState = FilterTriState.DISABLED,
    val bookmarked: FilterTriState = FilterTriState.DISABLED,
    val completed: FilterTriState = FilterTriState.DISABLED,
    val updateError: FilterTriState = FilterTriState.DISABLED,
) {

    /** True when at least one of the six view filters is set (IS or NOT). */
    val hasActiveFilter: Boolean
        get() = downloaded != FilterTriState.DISABLED ||
            unread != FilterTriState.DISABLED ||
            started != FilterTriState.DISABLED ||
            bookmarked != FilterTriState.DISABLED ||
            completed != FilterTriState.DISABLED ||
            updateError != FilterTriState.DISABLED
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
        val categories: List<Long> = emptyList(),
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
     * The include/exclude category rule of the global/automatic pass — the SAME rule
     * the worker's else branch applies when no scope is set, extracted so both call
     * sites cannot diverge: a title passes when it is in an included category (or
     * no included list is set) and in NO excluded category. An excluded category
     * always wins over an included one.
     */
    fun passesCategoryRule(
        mangaCategories: Collection<Long>,
        includedCategories: Collection<Long>,
        excludedCategories: Collection<Long>,
    ): Boolean {
        val included = includedCategories.isEmpty() ||
            mangaCategories.intersect(includedCategories).isNotEmpty()
        val excluded = mangaCategories.intersect(excludedCategories).isNotEmpty()
        return included && !excluded
    }

    /**
     * Automatic pass scope (camino 2 — the automatic update respects the library
     * view filters): `null` when no view filter is active, so the pass stays a
     * FULL pass bit for bit as today; otherwise the ids matching the filters,
     * possibly empty when nothing matches — INTERSECTED with the include/exclude
     * category rules, the same rules the global pass without a filter applies.
     * With both category lists empty the result is identical to before.
     */
    fun autoScope(
        library: List<Entry>,
        filters: LibraryUpdateFilters,
        errorMangaIds: Set<Long> = emptySet(),
        includedCategories: Collection<Long> = emptyList(),
        excludedCategories: Collection<Long> = emptyList(),
    ): List<Long>? {
        if (!filters.hasActiveFilter) return null
        val categoriesById = library.associate { it.id to it.categories }
        return ids(library, filters, errorMangaIds).filter { id ->
            passesCategoryRule(categoriesById[id].orEmpty(), includedCategories, excludedCategories)
        }
    }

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
            FilterTriState.DISABLED -> null
            FilterTriState.ENABLED_IS -> label
            FilterTriState.ENABLED_NOT -> except(label)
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
     * real limit, and `Data` throws `IllegalStateException` at enqueue time — exactly the
     * large-library crash this transport exists to prevent. A conservative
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

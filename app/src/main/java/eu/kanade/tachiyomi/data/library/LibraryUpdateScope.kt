package eu.kanade.tachiyomi.data.library

import eu.kanade.tachiyomi.source.model.SManga
import fork.core.library.FilterTriState
import fork.core.library.LibraryUpdateScope.Entry
import tachiyomi.core.common.preference.TriState
import tachiyomi.domain.library.model.LibraryManga
import tachiyomi.source.local.isLocal
import fork.core.library.LibraryUpdateFilters as CoreLibraryUpdateFilters
import fork.core.library.LibraryUpdateScope as CoreLibraryUpdateScope

// T-15.5 (PR de LibraryUpdateScope, 1 de las 3 escaladas de ADR-001): the DECISIONS of
// the scope live in :fork-core (fork.core.library.LibraryUpdateScope — pure JVM, tested
// there); this file keeps ONLY the seam with upstream's types: the upstream-typed
// [LibraryUpdateFilters] (mapped field by field into fork-core's) and the entries()
// flattening, which reads domain models (LibraryManga/SManga/isLocal) this fork module
// must not depend on. Call sites (LibraryViewModel, LibraryUpdateWorker,
// SettingsLibraryScreen) keep the same signatures they had before the migration — the
// typealiases below keep their imports valid — so the wiring change is zero lines.

/** Decisions, transport split and start decision: fork-core owns them. */
typealias LibraryFilterLabels = fork.core.library.LibraryFilterLabels
typealias ScopeTransportKind = fork.core.library.ScopeTransportKind
typealias ScopeTransport = fork.core.library.ScopeTransport
typealias StartDecision = fork.core.library.StartDecision
typealias ManualStart = fork.core.library.ManualStart

/**
 * T-D (PROMPT 12): the six library view filters, in upstream's TriState — the type the
 * preferences and the screen speak. The TriState semantics themselves are decided in
 * fork-core; this class maps into them field by field.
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
        get() = toCore().hasActiveFilter
}

private fun LibraryUpdateFilters.toCore() = CoreLibraryUpdateFilters(
    downloaded = downloaded.toFilterTriState(),
    unread = unread.toFilterTriState(),
    started = started.toFilterTriState(),
    bookmarked = bookmarked.toFilterTriState(),
    completed = completed.toFilterTriState(),
    updateError = updateError.toFilterTriState(),
)

/** The seam: upstream TriState → fork-core FilterTriState, constant by constant. */
private fun TriState.toFilterTriState() = when (this) {
    TriState.DISABLED -> FilterTriState.DISABLED
    TriState.ENABLED_IS -> FilterTriState.ENABLED_IS
    TriState.ENABLED_NOT -> FilterTriState.ENABLED_NOT
}

object LibraryUpdateScope {

    /** GREEN T-D: the pure decision, delegated to fork-core. */
    fun ids(
        library: List<Entry>,
        filters: LibraryUpdateFilters,
        errorMangaIds: Set<Long> = emptySet(),
    ): List<Long> = CoreLibraryUpdateScope.ids(library, filters.toCore(), errorMangaIds)

    /**
     * Builds the pure [Entry] list from the library + download counts, mirroring the
     * library screen: a title counts as downloaded when it is local or has any
     * downloaded chapter. Shared by the manual scope (LibraryViewModel) and the
     * automatic scope (LibraryUpdateWorker) so both read the screen's facts the
     * same way and cannot drift apart. The adapter side of the migration: it is the
     * only piece that reads domain models, so it stays here.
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
            categories = lm.categories,
        )
    }

    /** The pure category rule of the global/automatic pass, delegated to fork-core. */
    fun passesCategoryRule(
        mangaCategories: Collection<Long>,
        includedCategories: Collection<Long>,
        excludedCategories: Collection<Long>,
    ): Boolean = CoreLibraryUpdateScope.passesCategoryRule(
        mangaCategories,
        includedCategories,
        excludedCategories,
    )

    /** Automatic pass scope (camino 2): the pure decision, delegated to fork-core. */
    fun autoScope(
        library: List<Entry>,
        filters: LibraryUpdateFilters,
        errorMangaIds: Set<Long> = emptySet(),
        includedCategories: Collection<Long> = emptyList(),
        excludedCategories: Collection<Long> = emptyList(),
    ): List<Long>? = CoreLibraryUpdateScope.autoScope(
        library,
        filters.toCore(),
        errorMangaIds,
        includedCategories,
        excludedCategories,
    )

    /** Names of the active view filters for display, delegated to fork-core. */
    fun activeFilterLabels(
        filters: LibraryUpdateFilters,
        labels: LibraryFilterLabels,
        except: (String) -> String,
    ): List<String> = CoreLibraryUpdateScope.activeFilterLabels(filters.toCore(), labels, except)
}

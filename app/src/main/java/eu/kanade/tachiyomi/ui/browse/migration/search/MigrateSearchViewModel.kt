package eu.kanade.tachiyomi.ui.browse.migration.search

import androidx.lifecycle.viewModelScope
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Assisted
import dev.zacsweers.metro.AssistedFactory
import dev.zacsweers.metro.AssistedInject
import dev.zacsweers.metro.ContributesIntoMap
import dev.zacsweers.metrox.viewmodel.ManualViewModelAssistedFactory
import dev.zacsweers.metrox.viewmodel.ManualViewModelAssistedFactoryKey
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.data.source.SourceHealthStore
import eu.kanade.tachiyomi.extension.ExtensionManager
import eu.kanade.tachiyomi.network.NetworkHelper
import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.ui.browse.source.globalsearch.SearchItemResult
import eu.kanade.tachiyomi.ui.browse.source.globalsearch.SearchViewModel
import fork.core.search.SearchQueryPolicy
import kotlinx.coroutines.launch
import tachiyomi.data.source.SourceDescriptionFetcher
import tachiyomi.domain.chapter.interactor.GetChapterSummaryByMangaId
import tachiyomi.domain.manga.interactor.GetManga
import tachiyomi.domain.manga.interactor.NetworkToLocalManga
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.source.service.SourceManager
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@AssistedInject
class MigrateSearchViewModel(
    @Assisted val mangaId: Long,
    private val sourcePreferences: SourcePreferences,
    extensionManager: ExtensionManager,
    networkToLocalManga: NetworkToLocalManga,
    getManga: GetManga,
    preferences: SourcePreferences,
    private val sourceManager: SourceManager,
    sourceHealthStore: SourceHealthStore,
    private val descriptionFetcher: SourceDescriptionFetcher,
    private val getChapterSummaryByMangaId: GetChapterSummaryByMangaId,
    networkHelper: NetworkHelper,
) : SearchViewModel(
    sourcePreferences = sourcePreferences,
    sourceManager = sourceManager,
    extensionManager = extensionManager,
    networkToLocalManga = networkToLocalManga,
    getManga = getManga,
    preferences = preferences,
    sourceHealthStore = sourceHealthStore,
    descriptionFetcher = descriptionFetcher,
    networkHelper = networkHelper,
) {
    @AssistedFactory
    @ManualViewModelAssistedFactoryKey
    @ContributesIntoMap(AppScope::class)
    interface Factory : ManualViewModelAssistedFactory {
        fun create(mangaId: Long): MigrateSearchViewModel
    }

    // A-11: read live — a preference change must reach the next search.
    private val migrationSources get() = sourcePreferences.migrationSources.get()

    // fork.86: the outgoing query leaves CLEANED, like the migration list's does
    // (fork.85 SearchQueryPolicy) — the period glued to a word («Espada.») emptied
    // whole sources. Any query typed on this screen is cleaned on its way out too.
    override fun effectiveQuery(query: String): String = SearchQueryPolicy.clean(query)

    // Registro del motor (2026-12-18): this screen's run is the single-title migration.
    override val engineFlowLabel: String = "migrar uno"

    // fork.86 forced the relevance criterion on here (alwaysApplyRelevanceCriterion):
    // the partition + description rescue ran even with the «Filtrar resultados
    // irrelevantes» switch OFF. The owner's spec (2026-12-16) reverses that: the
    // filter applies to all three searches, baked into the migration LIST's
    // pipeline, but single-title migration RESPECTS the switch like Explorar
    // does — so the base class's false stands and the switch alone decides
    // whether SearchViewModel.search() partitions. The candidacy rule when it
    // does is unchanged: title OR description.

    // fork.86 partial 1: the description rescue's sheet fetch also brings the
    // candidate's chapter list — the SAME bounded request (3 in flight, 20 s),
    // never a fetch per raw result and never a second request.
    override val fetchRescueChapterCounts: Boolean = true

    // Owner's decision (2026-12-31): the per-source sheet-fetch COUNT cap
    // (SourceDescriptionFetcher.MAX_FETCHES_PER_PAGE = 6) does not govern
    // migrar uno. It is a cost budget inherited from Explorar's fetcher, not
    // a relevance criterion: a candidate past the cap whose title the scan
    // changed stayed unjudged and was lost — the exact case this flow's
    // description search exists for. Every undecided candidate here may fetch
    // its sheet; the fetcher's gate (3 in flight) and per-fetch timeout
    // (20 s) stay, and the page size bounds the count.
    override val unlimitedDescriptionFetches: Boolean = true

    // Owner's decision (2026-12-31, «el paralelismo queda en tres hasta
    // nuevo aviso», ratified the same night with «baja de ocho a tres»):
    // migrar uno searches with 3 lanes, not the shared 8. The 8-lane crowd
    // starves the extensions' WebView solvers and cooks the phone on long
    // runs (his 2026-12-31 test: battery 40.9 °C, SoC ~49–50 °C, the run
    // unfinished); 3 lanes trade a somewhat longer run for a much lighter
    // one. Explorar keeps the shared 8. This override was first tested on
    // the PR #269 branch; the squash merge only carried the sheet-cap
    // change, so it lands here.
    override val searchParallelism: Int = 3

    // Diagnóstico diferencial del 2027-01-01 (delta fork.87→fork.92): el
    // deadline de 20 s por página de búsqueda (OLEADA2, 2026-12-28) es
    // MENOR que un solve legítimo de Cloudflare/WebView (45 s el desafío,
    // 75 s el respaldo), así que toda fuente que necesita solve fracasa
    // por construcción en migrar uno y nunca puede tener éxito ahí; en
    // fork.87 no había deadline y esas fuentes completaban en 25–90 s.
    // Migrar uno vuelve a no tener deadline; Explorar conserva el suyo.
    override val sourceSearchTimeoutMs: Long = Long.MAX_VALUE

    // Afinado (2026-12-16), Pieza B: single-title migration searches by
    // description first, title as rescue — the owner's original design for
    // migrar uno, kept after the PR #180 experiment closed the bulk-list lane.
    override val descriptionFirstMigration: Boolean = true

    // The unresponsive-sources report of this flow is migrar uno's, not the
    // global search's (the owner's commission of 2026-12-17).
    override val unresponsiveFlowLabel: String = "migrar uno"

    // Diagnóstico de reinicio (2026-12-29): this flow's runs leave the
    // persisted start/end marks — it is the flow whose restart is in question.
    override val persistRunMarks: Boolean = true

    private var cachedLibraryChapterCount: Int? = null
    private var cachedLibraryLatestChapter: Double? = null
    private var librarySummaryRead = false

    /**
     * fork.86 partial 1: the original's chapter count from the LOCAL chapter
     * summary (the same GetChapterSummaryByMangaId read the migration list
     * uses for its original count) — a database read, no network. Cached for
     * the life of this search; 0 or a read failure stays null = unknown, and
     * an unknown original count judges no candidate by chapters.
     */
    override suspend fun libraryChapterCount(original: Manga): Int? {
        readLibrarySummary(original)
        return cachedLibraryChapterCount
    }

    /**
     * Afinado (2026-12-16): the original's LATEST chapter number from the SAME
     * local summary read as the count — no extra query. Unknown (null) when the
     * summary carries none; an unknown original latest judges no candidate by
     * latest chapter (the badge falls back to the count).
     */
    override suspend fun libraryLatestChapter(original: Manga): Double? {
        readLibrarySummary(original)
        return cachedLibraryLatestChapter
    }

    private suspend fun readLibrarySummary(original: Manga) {
        if (librarySummaryRead) return
        val summary = runCatching { getChapterSummaryByMangaId.await(original.id) }.getOrNull() ?: return
        librarySummaryRead = true
        cachedLibraryChapterCount = summary.chapterCount.toInt().takeIf { it > 0 }
        cachedLibraryLatestChapter = summary.latestChapterNumber?.takeIf { it >= 0 }
    }

    /**
     * fork.86: the raw title as the second pass, for a source that answered the
     * cleaned query with zero results. The query in flight usually IS the cleaned
     * title (the init below cleans it), so the raw spelling is recovered from the
     * library work in the state; a query the user typed with its punctuation still
     * on is its own fallback.
     */
    override fun rawQueryFallback(query: String): String? {
        if (query != SearchQueryPolicy.clean(query)) return query
        val rawTitle = state.value.from?.title ?: return null
        return rawTitle.takeIf { it != query && SearchQueryPolicy.clean(it) == query }
    }

    override val sortComparator = { map: Map<Source, SearchItemResult> ->
        compareBy<Source>(
            { (map[it] as? SearchItemResult.Success)?.isEmpty ?: true },
            { migrationSources.indexOf(it.id) },
        )
    }

    init {
        viewModelScope.launch {
            // A-12: a manga that no longer exists is a clean close of
            // this flow, not an NPE crash.
            val manga = getManga.await(mangaId) ?: return@launch
            // Diagnóstico de reinicio (2026-12-29): the VM's birth mark, plus
            // the orphan check — a persisted run start with no end after it
            // means the previous run died with its process or VM mid-search.
            recordRunDiag("VM de migrar uno NUEVA (instancia #$instanceId en este proceso): el init lanza la búsqueda.")
            val previousStart = sourcePreferences.migrateSearchRunStartedAt.get()
            val previousEnd = sourcePreferences.migrateSearchRunEndedAt.get()
            if (previousStart > 0 && previousEnd < previousStart) {
                val startTime = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(previousStart))
                recordRunDiag(
                    "La corrida anterior (iniciada a las $startTime) NO dejó marca de fin: " +
                        "el proceso o la VM murieron con la búsqueda en curso.",
                )
            }
            updateState {
                it.copy(
                    from = manga,
                    // fork.86: the search starts from the CLEANED title (the raw
                    // spelling survives in `from` — the raw fallback reads it there).
                    // A-12: seed only if the user has not typed yet — the
                    // async load must not overwrite their query.
                    searchQuery = it.searchQuery?.takeIf { q -> q.isNotBlank() }
                        ?: SearchQueryPolicy.clean(manga.title),
                )
            }
            markNextSearchOrigin("init")
            search()
        }
    }

    override suspend fun getEnabledSources(): List<Source> {
        return sourcePreferences.eligibleMigrationSourceIds(migrationSources)
            .mapNotNull { sourceManager.get(it) }
    }
}

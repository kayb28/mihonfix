package eu.kanade.tachiyomi.ui.browse.source.globalsearch

import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.data.source.SourceHealthStore
import eu.kanade.tachiyomi.extension.ExtensionManager
import eu.kanade.tachiyomi.network.NetworkHelper
import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.MangasPage
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.source.model.SMangaUpdate
import io.kotest.matchers.shouldBe
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import tachiyomi.core.common.preference.InMemoryPreferenceStore
import tachiyomi.data.source.SourceDescriptionFetcher
import tachiyomi.domain.manga.interactor.GetManga
import tachiyomi.domain.manga.interactor.NetworkToLocalManga
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.source.service.SourceManager
import java.util.concurrent.atomic.AtomicInteger

/**
 * P6 wiring tests (rama fix/p6-filter-global-migration): the «Filtrar resultados
 * irrelevantes» switch must reach the searches that call source.getSearchManga DIRECTLY.
 * The P6 fix (fork.58, PR #68) wired SearchRelevancePolicy ONLY into
 * SourceSearchPagingSource.postFilter — the per-source browse search — while the global
 * search and the migration search ride this very SearchViewModel.search() and saw the
 * same results with the switch on and off (fork.71: 18 irrelevant results either way in
 * the global search, 24 matches in migration).
 *
 * The contract, pinned through the real route (a GlobalSearchViewModel against a fake
 * source answering a query with its whole catalogue):
 *  1. Filter ON: the whole-catalogue answer filters down to the titles carrying AT
 *     LEAST ONE significant token of the query AS A WHOLE WORD (fork.74: ≥ 4
 *     letters, mid-word fragments and 3-letter words no longer decide — the
 *     fork.73 device test kept 8 irrelevant results in the migration search).
 *  2. Filter OFF: the whole catalogue rides through bit a bit — the pre-fix behaviour.
 *  3. Filter ON but a query with NO significant tokens never filters: the policy
 *     cannot decide, so nothing is discarded.
 *
 * MigrateSearchViewModel inherits this search() without overriding it, so the single
 * wire covers both screens — this class pins the shared route once. The link repair and
 * migration engines (SmartSourceSearchEngine, RepairLinksViewModel) call getSearchManga
 * DIRECTLY with their own candidate scoring and stay out of scope here (INTOCABLE, R10).
 *
 * Construction notes: logcat 0.4 is a no-op without an installed logger (CI-safe on the
 * JVM); the fake source is not a ContentFilterableSource, so applyEnabledContentFilters
 * passes the page through untouched; the InMemoryPreferenceStore keeps values on the
 * Preference objects held by the one SourcePreferences instance wired into the VM.
 */
class GlobalSearchRelevanceWireTest {

    private val preferenceStore = InMemoryPreferenceStore()
    private val preferences = SourcePreferences(preferenceStore)

    @BeforeEach
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        // The fake source speaks Spanish and is pinned, so the default PinnedOnly filter keeps it.
        preferences.enabledLanguages.set(setOf("es"))
        preferences.pinnedSources.set(setOf("1"))
    }

    @AfterEach
    fun tearDown() {
        Dispatchers.resetMain()
    }

    // --------------------------------------------------------------- fakes

    /** The problem source's answer: its whole catalogue — 20 titles sharing no query token. */
    private fun wholeCatalogue(): List<SManga> = listOf(
        entry(1, "One Piece — Vol. 1"), // the relevant one: «piece» as a whole word
        entry(2, "One Punch Man"), // fork.73 device test: survived on the 3-letter «one» — the fork.74 bar drops it
        entry(3, "Berserk of Gluttony"),
        entry(4, "Chainsaw Man"),
        entry(5, "Aqua Man Adventures"),
        entry(6, "Kaiju No. 8"),
        entry(7, "Tokyo Ghoul"),
        entry(8, "Death Note"),
        entry(9, "Vinland Saga"),
        entry(10, "Dragon Ball"),
        entry(11, "Hunter x Hunter"),
        entry(12, "Subiendo de Nivel 10.000 años en el futuro"),
        entry(13, "Ángel Densetsu"),
        entry(14, "Shingeki no Kyojin"),
        entry(15, "Vagabond"),
        entry(16, "Monster"),
        entry(17, "Bleach"),
        entry(18, "Slam Dunk"),
        entry(19, "Nana"),
        entry(20, "20th Century Boys"),
    )

    private fun entry(number: Int, mangaTitle: String): SManga = SManga.create().apply {
        url = "catalogo/$number"
        title = mangaTitle
    }

    /** Search calls the fake source received — the forced-relaunch test counts them. */
    private val searchCallCount = AtomicInteger(0)

    /** A GlobalSearchViewModel whose single enabled source answers with the catalogue. */
    private fun viewModel(query: String, filterOn: Boolean): GlobalSearchViewModel {
        preferences.filterIrrelevantSearchResults.set(filterOn)
        searchCallCount.set(0)

        val source = mockk<Source>()
        every { source.id } returns 1L
        every { source.name } returns "Catálogo Entero"
        every { source.lang } returns "es"
        every { source.supportsLatest } returns false
        every { source.getFilterList() } returns FilterList()
        coEvery { source.getSearchManga(any(), any(), any()) } answers {
            searchCallCount.incrementAndGet()
            MangasPage(wholeCatalogue(), false)
        }
        // The description rescue may fetch details for dropped candidates; this source
        // has none (blank description back), so every candidate stays dropped.
        coEvery { source.getMangaUpdate(any(), any(), any(), any()) } returns
            SMangaUpdate(SManga.create(), emptyList())

        val sourceManager = mockk<SourceManager>()
        every { sourceManager.sources } returns MutableStateFlow(listOf(source))
        coEvery { sourceManager.getAll() } returns listOf(source)
        coEvery { sourceManager.get(any()) } returns source
        coEvery { sourceManager.getOrStub(any()) } returns source
        coEvery { sourceManager.getOnlineSources() } returns emptyList()
        coEvery { sourceManager.getStubSources() } returns emptyList()

        val networkToLocalManga = mockk<NetworkToLocalManga>()
        coEvery { networkToLocalManga.invoke(any<List<Manga>>()) } answers { firstArg() }

        return GlobalSearchViewModel(
            initialQuery = query,
            initialExtensionFilter = null,
            sourcePreferences = preferences,
            sourceManager = sourceManager,
            extensionManager = mockk<ExtensionManager>(relaxed = true),
            networkToLocalManga = networkToLocalManga,
            getManga = mockk<GetManga>(relaxed = true),
            preferences = preferences,
            sourceHealthStore = SourceHealthStore(preferenceStore),
            descriptionFetcher = SourceDescriptionFetcher(),
            networkHelper = mockk<NetworkHelper>(relaxed = true),
        )
    }

    /** Waits for the only source's answer and returns the titles delivered to the UI. */
    private suspend fun GlobalSearchViewModel.awaitDeliveredTitles(): List<String> {
        val finalState = state.first { s ->
            s.items.isNotEmpty() && s.items.values.none { it is SearchItemResult.Loading }
        }
        return (finalState.items.values.single() as SearchItemResult.Success).result.map { it.title }
    }

    // ------------------------------------------------- contract: ON filters

    @Test
    fun `filter ON - a whole-catalogue answer filters down to the titles carrying a query token as a whole word`() =
        runTest {
            val vm = viewModel(query = "one piece", filterOn = true)
            // «One Punch Man» dropped: its only bridge to the query was the 3-letter
            // «one», which stopped deciding at the fork.74 4-letter bar.
            vm.awaitDeliveredTitles() shouldBe listOf(
                "One Piece — Vol. 1",
            )
        }

    // ------------------------------------------------ contract: OFF passes bit a bit

    @Test
    fun `filter OFF - the whole catalogue rides through bit a bit`() = runTest {
        val vm = viewModel(query = "one piece", filterOn = false)
        vm.awaitDeliveredTitles() shouldBe wholeCatalogue().map { it.title }
    }

    // ------------------------------------------------ contract: no significant tokens never filters

    @Test
    fun `filter ON and a query with no significant tokens never filters - the policy cannot decide`() =
        runTest {
            val vm = viewModel(query = "de la el", filterOn = true)
            vm.awaitDeliveredTitles() shouldBe wholeCatalogue().map { it.title }
        }

    // ------------------------------------------ contract: manual relaunch (auditoría fork.92)

    @Test
    fun `a completed run holds under a plain search and relaunches only when forced`() = runTest {
        val vm = viewModel(query = "one piece", filterOn = true)
        vm.awaitDeliveredTitles()
        // Delivered titles are not a settled run: the A-11 verdict
        // (lastSearchCompleted) lands at the end of the search coroutine.
        // engineReportReady is published after it, so it is the settle signal.
        vm.state.first { it.engineReportReady }
        val callsAfterFirstRun = searchCallCount.get()

        // The A-11 deduplication is synchronous: a plain search() on the same
        // query/filter/epoch launches nothing.
        vm.search()
        searchCallCount.get() shouldBe callsAfterFirstRun

        // The user's explicit search action forces a fresh pass over the source.
        vm.search(force = true)
        vm.state.first { s ->
            searchCallCount.get() > callsAfterFirstRun &&
                s.items.values.none { it is SearchItemResult.Loading }
        }
        searchCallCount.get() shouldBe callsAfterFirstRun + 1
    }
}

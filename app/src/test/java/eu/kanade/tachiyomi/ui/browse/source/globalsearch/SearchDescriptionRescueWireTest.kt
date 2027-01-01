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
import eu.kanade.tachiyomi.ui.browse.migration.search.MigrateSearchViewModel
import fork.core.search.DescriptionSearchPolicy.DescriptionSearchMode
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
import tachiyomi.domain.chapter.interactor.GetChapterSummaryByMangaId
import tachiyomi.domain.chapter.model.ChapterSummary
import tachiyomi.domain.manga.interactor.GetManga
import tachiyomi.domain.manga.interactor.NetworkToLocalManga
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.source.service.SourceManager
import java.util.concurrent.atomic.AtomicInteger

/**
 * P6 description-rescue wire tests (rama fix/p6-description-rescue-search-wire): P6 drops
 * by title only, and between sources the title is the WEAKEST signal (many translate or
 * rename it — the description matches ~90 %, the title ~70 %). These tests pin the
 * description chance in SearchViewModel.search() — the wire the global AND the migration
 * search share — under the criterion the owner CORRECTED to: per context.
 *
 * - MIGRATION (a real MigrateSearchViewModel carrying the library work in `from`): the
 *   rescue compares DESCRIPTION WITH DESCRIPTION — DescriptionSearchPolicy.isDescriptionStrong
 *   (the original work's synopsis vs the candidate's, romanized), NOT matchesDescription
 *   with the title as query. A candidate whose title shares NO token with the original's
 *   (a translation, «進撃の巨人» vs «Shingeki no Kyojin») but whose synopsis matches the
 *   original's → rescued and marked, EVEN with the Ajustes mode in «solo título» (the mode
 *   gates the global query→description rescue, not the migration pair rule); an irrelevant
 *   candidate with a DIFFERENT description stays discarded; the per-source fetch budget
 *   holds; a library entry without a description can never score (the policy floors blank
 *   pairs at 0.0), so not ONE fetch fires.
 *
 * - GLOBAL SEARCH (no original work to migrate): the QUERY against the candidate's
 *   description — matchesDescription, the TITLE_OR_DESCRIPTION criterion Explorar runs —
 *   rescued and marked as before, but ONLY when the Ajustes mode allows the description
 *   criterion: TITLE keeps P6 exactly, no rescue and not one fetch.
 *
 * Shared contracts: an irrelevant candidate with a different description stays discarded
 * (the already-decided one pays no fetch); the request budget is per flow — GLOBAL stops
 * at SourceDescriptionFetcher.MAX_FETCHES_PER_PAGE per source (over-cap candidates stay
 * dropped), MIGRATION spends its calibrated DESCRIPTION_FETCH_BUDGET (owner's calibration,
 * 2027-01-01, replacing the unlimited budget of 2026-12-31); the «Filtrar resultados irrelevantes» switch OFF keeps the pre-rescue behaviour
 * (everything rides through bit a bit, CERO fetch); a single-word query never decides by
 * description (the policy's own rule — global context only: in migration the query plays
 * no part).
 *
 * Construction notes: same harness as GlobalSearchRelevanceWireTest — the real
 * SourceDescriptionFetcher against a mockk source (getMangaUpdate answers per URL, with a
 * call counter for the budget assertions), logcat 0.4 is a no-op without an installed
 * logger, and the InMemoryPreferenceStore holds every value on one SourcePreferences.
 */
class SearchDescriptionRescueWireTest {

    private val preferenceStore = InMemoryPreferenceStore()
    private val preferences = SourcePreferences(preferenceStore)

    /** Detail-fetch counter — the budget and toggle assertions read it. */
    private val fetchCalls = AtomicInteger(0)

    /** Per-URL details the fake source's getMangaUpdate answers with. */
    private val details = mutableMapOf<String, String?>()

    @BeforeEach
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        // The fake source speaks Spanish and is pinned, so the default PinnedOnly filter keeps it.
        preferences.enabledLanguages.set(setOf("es"))
        preferences.pinnedSources.set(setOf("1"))
        // MigrateSearchViewModel.getEnabledSources() walks the migration sources list.
        preferences.migrationSources.set(listOf(1L))
    }

    @AfterEach
    fun tearDown() {
        Dispatchers.resetMain()
        details.clear()
        fetchCalls.set(0)
    }

    // --------------------------------------------------------------- fakes

    /**
     * The query's significant tokens are «attack» and «titan» («on» is a 2-letter
     * stopword): strong enough to decide by description, and neither generic nor
     * boilerplate in DescriptionSearchPolicy.
     */
    private val query = "attack on titan"

    /** The owner's case: the SAME synopsis travels across sources even when the title does not. */
    private val titansDescription =
        "Siglos atrás, la humanidad fue casi exterminada por los titan y sobrevivió tras " +
            "muros gigantes. Cuando uno colosal los atraviesa, Eren Jaeger jura expulsarlos."

    private val basketballDescription =
        "Hanamichi Sakuragi, un estudiante problemático, descubre el baloncesto y la " +
            "disciplina del deporte en equipo del instituto Shohoku."

    private fun entry(number: Int, mangaTitle: String, description: String? = null): SManga =
        SManga.create().apply {
            url = "catalogo/$number"
            title = mangaTitle
            this.description = description
        }

    /** A mocked source answering with [catalogue]; its getMangaUpdate serves [details] and counts fetches. */
    private fun fakeSource(catalogue: List<SManga>): Source {
        val source = mockk<Source>()
        every { source.id } returns 1L
        every { source.name } returns "Fuente Traductora"
        every { source.lang } returns "es"
        every { source.supportsLatest } returns false
        every { source.getFilterList() } returns FilterList()
        coEvery { source.getSearchManga(any(), any(), any()) } returns MangasPage(catalogue, false)
        coEvery { source.getMangaUpdate(any(), any(), any(), any()) } answers {
            fetchCalls.incrementAndGet()
            val url = firstArg<SManga>().url
            SMangaUpdate(
                SManga.create().apply { description = details[url] },
                emptyList(),
            )
        }
        return source
    }

    private fun sourceManagerOf(source: Source): SourceManager {
        val sourceManager = mockk<SourceManager>()
        every { sourceManager.sources } returns MutableStateFlow(listOf(source))
        coEvery { sourceManager.getAll() } returns listOf(source)
        coEvery { sourceManager.get(any()) } returns source
        coEvery { sourceManager.getOrStub(any()) } returns source
        coEvery { sourceManager.getOnlineSources() } returns emptyList()
        coEvery { sourceManager.getStubSources() } returns emptyList()
        return sourceManager
    }

    private fun networkToLocal(): NetworkToLocalManga {
        val networkToLocalManga = mockk<NetworkToLocalManga>()
        coEvery { networkToLocalManga.invoke(any<List<Manga>>()) } answers { firstArg() }
        return networkToLocalManga
    }

    /** A GlobalSearchViewModel whose single enabled source answers with [catalogue]. */
    private fun viewModel(
        catalogue: List<SManga>,
        filterOn: Boolean,
        query: String = this.query,
        // The Ajustes mode gates the GLOBAL rescue: TITLE keeps P6 exactly. The migration
        // tests below deliberately leave the mode in its default TITLE.
        mode: DescriptionSearchMode = DescriptionSearchMode.TITLE_OR_DESCRIPTION,
    ): GlobalSearchViewModel {
        preferences.filterIrrelevantSearchResults.set(filterOn)
        preferences.descriptionSearchMode.set(mode)
        fetchCalls.set(0)
        val source = fakeSource(catalogue)

        return GlobalSearchViewModel(
            initialQuery = query,
            initialExtensionFilter = null,
            sourcePreferences = preferences,
            sourceManager = sourceManagerOf(source),
            extensionManager = mockk<ExtensionManager>(relaxed = true),
            networkToLocalManga = networkToLocal(),
            getManga = mockk<GetManga>(relaxed = true),
            preferences = preferences,
            sourceHealthStore = SourceHealthStore(preferenceStore),
            descriptionFetcher = SourceDescriptionFetcher(),
            networkHelper = mockk<NetworkHelper>(relaxed = true),
        )
    }

    /**
     * A real MigrateSearchViewModel migrating [original] — it puts the library work in
     * `from` and searches BY ITS TITLE, so the rescue must judge description↔description
     * (the owner's correction), never the title-as-query.
     */
    private fun migrateViewModel(catalogue: List<SManga>, filterOn: Boolean, original: Manga): MigrateSearchViewModel {
        preferences.filterIrrelevantSearchResults.set(filterOn)
        fetchCalls.set(0)
        val source = fakeSource(catalogue)
        val getManga = mockk<GetManga>()
        coEvery { getManga.await(any()) } returns original

        return MigrateSearchViewModel(
            mangaId = original.id,
            sourcePreferences = preferences,
            extensionManager = mockk<ExtensionManager>(relaxed = true),
            networkToLocalManga = networkToLocal(),
            getManga = getManga,
            preferences = preferences,
            sourceManager = sourceManagerOf(source),
            sourceHealthStore = SourceHealthStore(preferenceStore),
            descriptionFetcher = SourceDescriptionFetcher(),
            networkHelper = mockk<NetworkHelper>(relaxed = true),
            // fork.86 partial 1: MigrateSearchViewModel requires the local chapter
            // summary interactor; the mock reports 0 = unknown, so the original
            // count stays unknown and no candidate is judged by chapters (this
            // harness predates the chapter badge and asserts rescue behavior only).
            getChapterSummaryByMangaId = mockk<GetChapterSummaryByMangaId>().also {
                coEvery { it.await(any()) } returns ChapterSummary(chapterCount = 0L, latestChapterNumber = null)
            },
        )
    }

    /** The library work being migrated — what MigrateSearchViewModel puts in `from`. */
    private fun libraryManga(title: String, description: String?): Manga =
        Manga.create().copy(id = 42L, source = 1L, title = title, description = description)

    /** Waits for the only source's answer and returns the delivered result. */
    private suspend fun SearchViewModel.awaitDelivered(): SearchItemResult.Success =
        state.first { s ->
            s.items.isNotEmpty() && s.items.values.none { it is SearchItemResult.Loading }
        }.items.values.single() as SearchItemResult.Success

    /**
     * The same wait for the single-title migration's ViewModel, which since
     * the 2027-01-01 transplant no longer extends [SearchViewModel] (it runs
     * on the bulk list's engine) but exposes the same state.
     */
    private suspend fun MigrateSearchViewModel.awaitDelivered(): SearchItemResult.Success =
        state.first { s ->
            s.items.isNotEmpty() && s.items.values.none { it is SearchItemResult.Loading }
        }.items.values.single() as SearchItemResult.Success

    // ------------------------------- global: translated title, matching description

    @Test
    fun `global - a translated title with no common word but a matching description is rescued and marked`() =
        runTest {
            // «Shingeki no Kyojin» shares NO token with «attack on titan» — P6 drops it on
            // the title alone. Its detail description carries «titan» and is long enough to
            // decide, so the rescue keeps it, AFTER the title hit and MARKED. The Ajustes
            // mode (TITLE_OR_DESCRIPTION here) allows the description criterion.
            details["catalogo/2"] = titansDescription
            val catalogue = listOf(
                entry(1, "Attack on Titan — Edición Española"), // title hit: untouched, unmarked
                entry(2, "Shingeki no Kyojin"), // renamed title → dropped → description rescues
                entry(3, "Slam Dunk"), // dropped, fetched description does not match
            )
            details["catalogo/3"] = basketballDescription

            val delivered = viewModel(catalogue, filterOn = true).awaitDelivered()

            delivered.result.map { it.title } shouldBe listOf(
                "Attack on Titan — Edición Española",
                "Shingeki no Kyojin",
            )
            delivered.rescuedByDescription shouldBe setOf("catalogo/2")
        }

    @Test
    fun `global - modo TITLE keeps P6 exactly - no rescue and not one fetch`() =
        runTest {
            // The SAME inputs as the rescue above, but the Ajustes mode is «solo título»:
            // the global rescue is gated OFF — the candidate whose fetched description
            // WOULD match stays dropped and not ONE detail fetch fires.
            details["catalogo/2"] = titansDescription
            val catalogue = listOf(
                entry(1, "Attack on Titan — Edición Española"),
                entry(2, "Shingeki no Kyojin"), // its details[...] WOULD match — TITLE says no
            )

            val delivered = viewModel(catalogue, filterOn = true, mode = DescriptionSearchMode.TITLE)
                .awaitDelivered()

            delivered.result.map { it.title } shouldBe listOf("Attack on Titan — Edición Española")
            delivered.rescuedByDescription shouldBe emptySet()
            fetchCalls.get() shouldBe 0
        }

    @Test
    fun `global - an irrelevant result with a different description stays discarded`() =
        runTest {
            // One decided candidate (the description came WITH the search — no fetch for
            // it) and one undecided candidate whose fetched description does not match:
            // both stay dropped, and only the undecided one paid a detail fetch.
            details["catalogo/3"] = basketballDescription
            val catalogue = listOf(
                entry(1, "Attack on Titan — Edición Española"), // title hit
                entry(
                    2,
                    "Berserk of Gluttony",
                    description = "Un espadachín marcado carga su enorme " +
                        "hoja contra demonios y apuestas mortales en un mundo hostil y medieval.",
                ),
                entry(3, "Slam Dunk"), // blank → fetched → basketball does not match
            )

            val delivered = viewModel(catalogue, filterOn = true).awaitDelivered()

            delivered.result.map { it.title } shouldBe listOf("Attack on Titan — Edición Española")
            delivered.rescuedByDescription shouldBe emptySet()
            fetchCalls.get() shouldBe 1
        }

    @Test
    fun `global - the per-source fetch budget is respected - over-cap candidates stay dropped`() =
        runTest {
            // Nine dropped candidates, ALL with unknown descriptions whose fetched details
            // would match: the rescue must stop at MAX_FETCHES_PER_PAGE fetches and keep
            // only the first six.
            val overCap = SourceDescriptionFetcher.MAX_FETCHES_PER_PAGE + 3
            val catalogue = (1..overCap).map { number ->
                entry(number, "Obra Traducida $number").also {
                    details[it.url] = titansDescription
                }
            }

            val delivered = viewModel(catalogue, filterOn = true).awaitDelivered()

            fetchCalls.get() shouldBe SourceDescriptionFetcher.MAX_FETCHES_PER_PAGE
            delivered.result.size shouldBe SourceDescriptionFetcher.MAX_FETCHES_PER_PAGE
            delivered.rescuedByDescription shouldBe catalogue
                .take(SourceDescriptionFetcher.MAX_FETCHES_PER_PAGE)
                .map { it.url }
                .toSet()
        }

    @Test
    fun `global - filter OFF - everything rides through bit a bit and not one description fetch fires`() =
        runTest {
            val catalogue = listOf(
                entry(1, "Attack on Titan — Edición Española"),
                entry(2, "Shingeki no Kyojin"),
                entry(3, "Slam Dunk"),
            )

            val delivered = viewModel(catalogue, filterOn = false).awaitDelivered()

            delivered.result.map { it.title } shouldBe catalogue.map { it.title }
            delivered.rescuedByDescription shouldBe emptySet()
            fetchCalls.get() shouldBe 0
        }

    @Test
    fun `global - a single-word query never rescues by description - the rescue fires no fetch`() =
        runTest {
            // «berserk» has ONE significant token: the policy cannot decide by description
            // (too many false positives), so the rescue is skipped BEFORE any fetch and the
            // dropped candidates stay dropped on the title verdict alone.
            val catalogue = listOf(
                entry(1, "Shingeki no Kyojin"),
                entry(2, "Slam Dunk"),
                entry(3, "Berserk of Gluttony"), // shares the token with the query: kept
            )

            val vm = viewModel(catalogue, filterOn = true, query = "berserk")
            val delivered = vm.awaitDelivered()

            delivered.result.map { it.title } shouldBe listOf("Berserk of Gluttony")
            delivered.rescuedByDescription shouldBe emptySet()
            fetchCalls.get() shouldBe 0
        }

    // ------------------------------- migration: description WITH description (the correction)

    @Test
    fun `migration - a translated title with no common word is rescued when its description matches the ORIGINAL's`() =
        runTest {
            // The owner's correction, end to end: the library work is «Shingeki no Kyojin»,
            // so the migration search queries by that title — and «進撃の巨人» shares NO
            // token with it. Its fetched synopsis IS the original's (identical across
            // sources): isDescriptionStrong(original, candidate) rescues and MARKS it —
            // matchesDescription(title-as-query) could never have rescued it (the synopsis
            // carries neither «shingeki» nor «kyojin»). The Ajustes mode stays in its
            // default «solo título» ON PURPOSE: the migration pair rule is not the browse
            // mode's business. ORDER (afinado, 2026-12-16): in «migrar uno» the
            // description speaks FIRST, so the description-strong candidate LEADS the
            // merged results and the title hit follows — this test predates Pieza B
            // and expected the old rescue order (title first); the sixth CI check
            // caught the stale expectation, not a lost rescue.
            details["catalogo/2"] = titansDescription
            val catalogue = listOf(
                entry(1, "Shingeki no Kyojin — Edición Fantrans"), // title hit: untouched, unmarked
                entry(2, "進撃の巨人"), // translated title → dropped → description↔description rescues
                entry(3, "Slam Dunk", description = basketballDescription), // decided, different: stays out
            )
            val original = libraryManga("Shingeki no Kyojin", titansDescription)

            val delivered = migrateViewModel(catalogue, filterOn = true, original).awaitDelivered()

            delivered.result.map { it.title } shouldBe listOf(
                "進撃の巨人",
                "Shingeki no Kyojin — Edición Fantrans",
            )
            delivered.rescuedByDescription shouldBe setOf("catalogo/2")
            fetchCalls.get() shouldBe 1 // only the undecided «進撃の巨人» paid a fetch
        }

    @Test
    fun `migration - an irrelevant candidate with a different description stays discarded`() =
        runTest {
            // Decided candidates cost no fetch; an undecided one whose fetched synopsis is
            // NOT the original's pays its fetch and stays dropped — description↔description
            // has to be STRONG (similarity or shared anchors), not merely present.
            val berserkDescription = "Un espadachín marcado carga su enorme hoja contra " +
                "demonios y apuestas mortales en un mundo hostil y medieval."
            details["catalogo/3"] = basketballDescription
            val catalogue = listOf(
                entry(1, "Shingeki no Kyojin — Edición Fantrans"), // title hit
                entry(2, "Berserk of Gluttony", description = berserkDescription), // decided: no fetch
                entry(3, "Slam Dunk"), // blank → fetched → basketball is not the original's
            )
            val original = libraryManga("Shingeki no Kyojin", titansDescription)

            val delivered = migrateViewModel(catalogue, filterOn = true, original).awaitDelivered()

            delivered.result.map { it.title } shouldBe listOf("Shingeki no Kyojin — Edición Fantrans")
            delivered.rescuedByDescription shouldBe emptySet()
            fetchCalls.get() shouldBe 1
        }

    @Test
    fun `migration - the calibrated fetch cap - over-cap undecided candidates stay dropped`() =
        runTest {
            // Nine dropped candidates whose fetched synopses WOULD match the original's:
            // migrar uno's budget is the calibrated DESCRIPTION_FETCH_BUDGET of
            // MigrateSearchViewModel (owner's calibration, 2027-01-01 — it started at
            // the bulk value below after the unlimited budget of 2026-12-31 completed
            // but cost ~11 min and real heat; it is raised step by step until the
            // candidate count matches the unlimited run's). Keep the two in step:
            // when the budget is raised, this test's bound rises with it.
            val cap = SourceDescriptionFetcher.MAX_FETCHES_PER_PAGE
            val overCap = cap + 3
            val catalogue = (1..overCap).map { number ->
                entry(number, "Obra Diferente $number").also {
                    details[it.url] = titansDescription
                }
            }
            val original = libraryManga("Shingeki no Kyojin", titansDescription)

            val delivered = migrateViewModel(catalogue, filterOn = true, original).awaitDelivered()

            fetchCalls.get() shouldBe cap
            delivered.result.size shouldBe cap
            delivered.rescuedByDescription shouldBe catalogue
                .take(cap)
                .map { it.url }
                .toSet()
        }

    @Test
    fun `migration - a library work without a description never fires a single fetch`() =
        runTest {
            // The policy floors a blank side at 0.0: with NO synopsis on the library work
            // no pair can ever score, so the rescue skips BEFORE firing a single fetch —
            // even for a decided candidate whose synopsis would have matched. The dropped
            // candidates stay dropped on the title verdict alone.
            details["catalogo/2"] = titansDescription
            val catalogue = listOf(
                entry(1, "Shingeki no Kyojin — Edición Fantrans"), // title hit
                entry(2, "進撃の巨人"), // blank; its details[...] would match a real original
                entry(3, "Totally Different", description = titansDescription), // decided: no fetch
            )
            val original = libraryManga("Shingeki no Kyojin", description = null)

            val delivered = migrateViewModel(catalogue, filterOn = true, original).awaitDelivered()

            delivered.result.map { it.title } shouldBe listOf("Shingeki no Kyojin — Edición Fantrans")
            delivered.rescuedByDescription shouldBe emptySet()
            fetchCalls.get() shouldBe 0
        }
}

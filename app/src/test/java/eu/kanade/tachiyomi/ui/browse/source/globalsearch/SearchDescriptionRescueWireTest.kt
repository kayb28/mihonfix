package eu.kanade.tachiyomi.ui.browse.source.globalsearch

import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.data.source.SourceHealthStore
import eu.kanade.tachiyomi.extension.ExtensionManager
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
 * P6 description-rescue wire tests (rama fix/p6-description-rescue-search-wire): P6 drops
 * by title only, and between sources the title is the WEAKEST signal (many translate or
 * rename it — the description matches ~90 %, the title ~70 %). These tests pin the
 * description chance in SearchViewModel.search() — the wire the global AND the migration
 * search share (MigrateSearchViewModel inherits this search(), so the single wire covers
 * both screens; the migration-specific mark/no-auto-select contract lives in
 * MigratingManga and its tests):
 *
 *  1. A dropped candidate whose FETCHED description strongly matches the query per
 *     DescriptionSearchPolicy (the same TITLE_OR_DESCRIPTION criterion Explorar runs) is
 *     rescued — shown AFTER the title hits — and its URL rides the Success marked
 *     [SearchItemResult.Success.rescuedByDescription].
 *  2. An irrelevant candidate with a DIFFERENT description stays discarded — decided ones
 *     (description came with the search) pay no fetch, fetched-but-unmatching ones drop.
 *  3. The request budget holds: at most SourceDescriptionFetcher.MAX_FETCHES_PER_PAGE
 *     detail fetches per source, over-cap candidates stay dropped.
 *  4. The «Filtrar resultados irrelevantes» switch OFF keeps the pre-rescue behaviour:
 *     everything rides through bit a bit and NOT ONE description fetch fires.
 *  5. A single-word query never decides by description (the policy's own rule) — the
 *     rescue skips entirely and NOT ONE fetch fires.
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

    /** The translation the owner ran into: a source that answers with the RENAMED title. */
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

    /** A GlobalSearchViewModel whose single enabled source answers with [catalogue]. */
    private fun viewModel(
        catalogue: List<SManga>,
        filterOn: Boolean,
        query: String = this.query,
    ): GlobalSearchViewModel {
        preferences.filterIrrelevantSearchResults.set(filterOn)
        fetchCalls.set(0)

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
        )
    }

    /** Waits for the only source's answer and returns the delivered result. */
    private suspend fun GlobalSearchViewModel.awaitDelivered(): SearchItemResult.Success =
        state.first { s ->
            s.items.isNotEmpty() && s.items.values.none { it is SearchItemResult.Loading }
        }.items.values.single() as SearchItemResult.Success

    // --------------------------------------- contract 1: translated title, matching description

    @Test
    fun `a translated title with no common word but a matching description is rescued and marked`() =
        runTest {
            // «Shingeki no Kyojin» shares NO token with «attack on titan» — P6 drops it on
            // the title alone. Its detail description carries «titan» and is long enough
            // to decide, so the rescue keeps it, AFTER the title hit and MARKED.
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

    // --------------------------------------- contract 2: different description stays dropped

    @Test
    fun `an irrelevant result with a different description stays discarded`() =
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

    // --------------------------------------- contract 3: request budget respected

    @Test
    fun `the per-source fetch budget is respected - over-cap candidates stay dropped`() =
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

    // --------------------------------------- contract 4: toggle OFF changes nothing

    @Test
    fun `filter OFF - everything rides through bit a bit and not one description fetch fires`() =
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

    // ------------------------------- contract 5: single-word query never decides by description

    @Test
    fun `a single-word query never rescues by description - the rescue fires no fetch`() =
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
}

package eu.kanade.tachiyomi.ui.browse.source.globalsearch

import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.data.source.SourceHealthStore
import eu.kanade.tachiyomi.extension.ExtensionManager
import eu.kanade.tachiyomi.network.NetworkHelper
import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.MangasPage
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.source.model.SMangaUpdate
import eu.kanade.tachiyomi.ui.browse.migration.search.MigrateSearchViewModel
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.collections.shouldNotContain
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
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

/**
 * fork.86 wire tests — single-title migration («migrar uno») searches with the same
 * three criteria as the migration list, behind hooks Explorar does not activate:
 *
 *  (a) The relevance partition + description rescue run in migration when the
 *      «Filtrar resultados irrelevantes» switch is ON, and the raw page rides
 *      through when it is OFF — migrar uno respects the switch (owner's spec,
 *      2026-12-16; fork.86 forced the criterion on). Either way the afinado's
 *      description-first pass leads and marks its own candidates, and the
 *      candidacy rule when the filter runs is title OR description.
 *  (b) The outgoing query leaves CLEANED (effectiveQuery = SearchQueryPolicy.clean):
 *      the library title «El Despertar de la Espada. Viento y Nubes» reaches the
 *      source as «El Despertar de la Espada Viento y Nubes», in ONE pass when the
 *      source answers it.
 *  (c) The raw fallback (rawQueryFallback) fires ONLY when a source answers the
 *      cleaned query with ZERO results: that source — and only that source — is
 *      retried once with the raw title, and its answer rides the same criterion.
 *      Explorar (hook null) never retries: one pass per source, bit a bit.
 *
 * Construction notes: same harness as SearchDescriptionRescueWireTest — a mockk
 * source recording every query it receives, the real SourceDescriptionFetcher,
 * logcat 0.4 a no-op without an installed logger, one InMemoryPreferenceStore.
 */
class MigrateSearchFork86WireTest {

    private val preferenceStore = InMemoryPreferenceStore()
    private val preferences = SourcePreferences(preferenceStore)

    /** Every query the fake source received, in arrival order. */
    private val seenQueries = CopyOnWriteArrayList<String>()

    /** Detail-fetch counter (the description rescue's fetches). */
    private val fetchCalls = AtomicInteger(0)

    /** Per-URL details the fake source's getMangaUpdate answers with. */
    private val details = mutableMapOf<String, String?>()

    /** Per-URL chapter counts the fake source's getMangaUpdate answers with. */
    private val chapterCounts = mutableMapOf<String, Int>()

    /** The library copy's local chapter count (fork.86 partial 1); 0 = unknown. */
    private var originalChapterCount = 0L

    @BeforeEach
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        preferences.enabledLanguages.set(setOf("es"))
        preferences.pinnedSources.set(setOf("1"))
        // MigrateSearchViewModel.getEnabledSources() walks the migration sources list.
        preferences.migrationSources.set(listOf(1L))
    }

    @AfterEach
    fun tearDown() {
        Dispatchers.resetMain()
        seenQueries.clear()
        details.clear()
        chapterCounts.clear()
        originalChapterCount = 0L
        fetchCalls.set(0)
    }

    // --------------------------------------------------------------- fakes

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

    /** A mocked source whose search answer is [answer] per query; it records every query. */
    private fun fakeSource(answer: (String) -> List<SManga>): Source {
        val source = mockk<Source>()
        every { source.id } returns 1L
        every { source.name } returns "Fuente del Caso"
        every { source.lang } returns "es"
        every { source.supportsLatest } returns false
        every { source.getFilterList() } returns FilterList()
        coEvery { source.getSearchManga(any(), any(), any()) } answers {
            val query = secondArg<String>()
            seenQueries += query
            MangasPage(answer(query), false)
        }
        coEvery { source.getMangaUpdate(any(), any(), any(), any()) } answers {
            fetchCalls.incrementAndGet()
            val url = firstArg<SManga>().url
            // fork.86 partial 1: the sheet fetch asks for chapters too — the fake
            // answers with chapterCounts[url] dummy chapters (none by default).
            val chapters = List(chapterCounts[url] ?: 0) { index ->
                SChapter.create().apply {
                    this.url = "$url/capitulo/${index + 1}"
                    name = "Capítulo ${index + 1}"
                    chapter_number = (index + 1).toFloat()
                }
            }
            SMangaUpdate(
                SManga.create().apply { description = details[url] },
                chapters,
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

    private fun migrateViewModel(answer: (String) -> List<SManga>, filterOn: Boolean, original: Manga) =
        MigrateSearchViewModel(
            mangaId = original.id,
            sourcePreferences = preferences,
            extensionManager = mockk<ExtensionManager>(relaxed = true),
            networkToLocalManga = networkToLocal(),
            getManga = mockk<GetManga>().also { getManga ->
                coEvery { getManga.await(any()) } returns original
            },
            preferences = preferences.also { it.filterIrrelevantSearchResults.set(filterOn) },
            sourceManager = sourceManagerOf(fakeSource(answer)),
            sourceHealthStore = SourceHealthStore(preferenceStore),
            descriptionFetcher = SourceDescriptionFetcher(),
            networkHelper = mockk<NetworkHelper>(relaxed = true),
            getChapterSummaryByMangaId = mockk<GetChapterSummaryByMangaId>().also {
                coEvery { it.await(any()) } returns ChapterSummary(
                    chapterCount = originalChapterCount,
                    latestChapterNumber = null,
                )
            },
        )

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

    // ------------------------------------- (a) the criterion rides the browse switch

    @Test
    fun `migration - switch OFF rides everything through - no description pass and no marks`() =
        runTest {
            // The owner's spec: «migrar uno» RESPECTS the switch — with it OFF
            // nothing is partitioned or rescued: the whole raw page rides
            // through in page order. And since the owner's map of 2027-01-01
            // (title first, description as rescue), a title side that DID
            // deliver never pays the description pass: no fetch, no mark —
            // under the description-first map this same fixture led with the
            // description candidate, marked, at the cost of one fetch.
            details["catalogo/2"] = titansDescription
            val catalogue = listOf(
                entry(1, "Shingeki no Kyojin — Edición Fantrans"), // title hit
                entry(2, "進撃の巨人"), // translated title → would rescue by description
                entry(3, "Slam Dunk", description = basketballDescription), // noise: rides with the switch OFF
            )
            val original = libraryManga("Shingeki no Kyojin", titansDescription)

            val delivered = migrateViewModel({ catalogue }, filterOn = false, original).awaitDelivered()

            delivered.result.map { it.title } shouldBe listOf(
                "Shingeki no Kyojin — Edición Fantrans",
                "進撃の巨人",
                "Slam Dunk",
            )
            delivered.rescuedByDescription shouldBe emptySet()
            fetchCalls.get() shouldBe 0 // the raw page delivered: the description never pays
        }

    @Test
    fun `migration - switch ON applies title OR description - the rescued candidate leads and the noise drops`() =
        runTest {
            // Same catalogue with the switch ON: the title pass's partition +
            // its internal description rescue run, the irrelevant one — whose
            // decided description is a different work's — drops, and the
            // description-rescued candidate leads the merged results (the
            // title hit is never lost). No standalone description pass runs:
            // the title side delivered.
            details["catalogo/2"] = titansDescription
            val catalogue = listOf(
                entry(1, "Shingeki no Kyojin — Edición Fantrans"), // title hit
                entry(2, "進撃の巨人"), // translated title → description↔description rescues
                entry(3, "Slam Dunk", description = basketballDescription), // decided, different: out
            )
            val original = libraryManga("Shingeki no Kyojin", titansDescription)

            val delivered = migrateViewModel({ catalogue }, filterOn = true, original).awaitDelivered()

            delivered.result.map { it.title } shouldBe listOf(
                "進撃の巨人",
                "Shingeki no Kyojin — Edición Fantrans",
            )
            delivered.rescuedByDescription shouldBe setOf("catalogo/2")
            fetchCalls.get() shouldBe 1 // the title pass's rescue fetch — no second one
        }

    // ------------------------------------- (b) the outgoing query leaves cleaned, one pass

    @Test
    fun `migration - the source receives the cleaned query and one answering pass is all it gets`() =
        runTest {
            // The fork.85 case, now on «migrar uno»: the period glued to «Espada.»
            // never leaves the app. The source answers the cleaned query, so the raw
            // fallback must NOT fire — exactly one recorded query, the cleaned one.
            val catalogue = listOf(entry(1, "El Despertar de la Espada Viento y Nubes"))
            val original = libraryManga("El Despertar de la Espada. Viento y Nubes", description = null)

            val delivered = migrateViewModel({ catalogue }, filterOn = true, original).awaitDelivered()

            seenQueries shouldBe listOf("El Despertar de la Espada Viento y Nubes")
            delivered.result.map { it.title } shouldBe listOf("El Despertar de la Espada Viento y Nubes")
        }

    // ------------------------------------- (c) raw fallback only on a zero answer

    @Test
    fun `migration - a source answering zero to the cleaned query is retried once with the raw title`() =
        runTest {
            // This source splits the cleaned query its own way and finds nothing; with
            // the raw spelling it finds the work (spelled with its period). The retry's
            // answer rides the same criterion — the relevance policy normalizes the
            // punctuation, so the raw-spelled title passes on its own tokens.
            val rawTitle = "El Despertar de la Espada. Viento y Nubes"
            val answer: (String) -> List<SManga> = { query ->
                if (query == rawTitle) listOf(entry(1, rawTitle)) else emptyList()
            }
            val original = libraryManga(rawTitle, description = null)

            val delivered = migrateViewModel(answer, filterOn = true, original).awaitDelivered()

            seenQueries shouldBe listOf("El Despertar de la Espada Viento y Nubes", rawTitle)
            delivered.result.map { it.title } shouldBe listOf(rawTitle)
        }

    @Test
    fun `global - a zero answer never retries - Explorar keeps its single pass per source`() = runTest {
        // The raw fallback is migration-only: GlobalSearchViewModel leaves the hook
        // null, so a source answering zero gets exactly ONE call, as before fork.86.
        preferences.filterIrrelevantSearchResults.set(true)
        val vm = GlobalSearchViewModel(
            initialQuery = "El Despertar de la Espada. Viento y Nubes",
            initialExtensionFilter = null,
            sourcePreferences = preferences,
            sourceManager = sourceManagerOf(fakeSource { emptyList() }),
            extensionManager = mockk<ExtensionManager>(relaxed = true),
            networkToLocalManga = networkToLocal(),
            getManga = mockk<GetManga>(relaxed = true),
            preferences = preferences,
            sourceHealthStore = SourceHealthStore(preferenceStore),
            descriptionFetcher = SourceDescriptionFetcher(),
            networkHelper = mockk<NetworkHelper>(relaxed = true),
        )

        val delivered = vm.awaitDelivered()

        delivered.result shouldBe emptyList()
        seenQueries shouldBe listOf("El Despertar de la Espada. Viento y Nubes")
    }

    // --------------------------- (d) fork.86 partial 1: chapter difference at presentation

    @Test
    fun `migration - a rescued candidate shows its chapter delay from the same sheet fetch`() =
        runTest {
            // The translated title is rescued by the title pass's internal
            // description rescue (switch ON — since the 2027-01-01 map the
            // rescue lives there, not in a standalone pass); its sheet — the
            // ONE fetch the rescue already paid (fetchCalls stays 1) —
            // reports 90 chapters against the library copy's local 100: the
            // result carries «va 10 caps atrás» for its URL, computed by
            // ChapterDifferencePolicy.
            details["catalogo/2"] = titansDescription
            chapterCounts["catalogo/2"] = 90
            originalChapterCount = 100L
            val catalogue = listOf(
                entry(1, "Shingeki no Kyojin — Edición Fantrans"),
                entry(2, "進撃の巨人"),
            )
            val original = libraryManga("Shingeki no Kyojin", titansDescription)

            val delivered = migrateViewModel({ catalogue }, filterOn = true, original).awaitDelivered()

            delivered.rescuedByDescription shouldBe setOf("catalogo/2")
            delivered.chaptersBehindByUrl shouldBe mapOf("catalogo/2" to 10)
            fetchCalls.get() shouldBe 1 // chapters rode the description fetch — no second request
        }

    @Test
    fun `migration - an unknown candidate or original count is not judged by chapters`() =
        runTest {
            // Same rescue, but the sheet reports NO chapters (count unknown): the
            // candidate still rescues and carries NO delay — unknown never judges.
            details["catalogo/2"] = titansDescription
            originalChapterCount = 100L
            val catalogue = listOf(entry(2, "進撃の巨人"))
            val original = libraryManga("Shingeki no Kyojin", titansDescription)

            val delivered = migrateViewModel({ catalogue }, filterOn = true, original).awaitDelivered()

            delivered.rescuedByDescription shouldBe setOf("catalogo/2")
            delivered.chaptersBehindByUrl shouldBe emptyMap()
        }

    @Test
    fun `migration - a rescued candidate not behind shows no delay`() = runTest {
        // 120 chapters against the library's 100: chaptersBehind floors at 0 and
        // only delays > 0 are presented.
        details["catalogo/2"] = titansDescription
        chapterCounts["catalogo/2"] = 120
        originalChapterCount = 100L
        val catalogue = listOf(entry(2, "進撃の巨人"))
        val original = libraryManga("Shingeki no Kyojin", titansDescription)

        val delivered = migrateViewModel({ catalogue }, filterOn = true, original).awaitDelivered()

        delivered.chaptersBehindByUrl shouldBe emptyMap()
    }

    // ------------------------------------------- escalation (owner, 2027-01-01)

    private val kajiyaDescription =
        "Eizo, un herrero cansado de la ciudad, abre una fragua tranquila en un " +
            "pueblo junto al lago y vive sin prisas con su gata."

    @Test
    fun `migration - title side empty - the last-resort description pass escalates until a form decides`() =
        runTest {
            // The raw page (switch OFF) answers nothing to the title as typed,
            // so the last-resort description pass runs. The source answers ONLY
            // the longest-word form («hajimeru»): the full title and the
            // two-longest-words forms come back empty, the escalation reaches
            // the third form, the candidate's description confirms it
            // (decisive) and the remaining forms never fire.
            val candidate = entry(1, "Kajiya de Hajimeru Isekai Slow Life", kajiyaDescription)
            val original = libraryManga("Kajiya de Hajimeru Isekai Slow Life", kajiyaDescription)

            val delivered = migrateViewModel(
                { query -> if (query == "hajimeru") listOf(candidate) else emptyList() },
                filterOn = false,
                original,
            ).awaitDelivered()

            delivered.result.map { it.title } shouldBe listOf("Kajiya de Hajimeru Isekai Slow Life")
            delivered.rescuedByDescription shouldBe setOf("catalogo/1")
            // The two-longest-words form is «hajimeru kajiya»: kajiya and
            // isekai tie at six letters and the stable sort keeps title order.
            seenQueries shouldContain "hajimeru kajiya"
            seenQueries shouldContain "hajimeru"
            seenQueries shouldNotContain "kajiya de"
            seenQueries shouldNotContain "kajiya"
        }

    @Test
    fun `migration - a decisive first form stops the last-resort escalation`() = runTest {
        // The raw page misses the title as typed (the source's index is
        // case-sensitive lower-case), so the last-resort description pass
        // runs — and its first form, the full cleaned title, answers at once
        // with the confirmed candidate: no other query form fires.
        val candidate = entry(1, "Kajiya de Hajimeru Isekai Slow Life", kajiyaDescription)
        val original = libraryManga("Kajiya de Hajimeru Isekai Slow Life", kajiyaDescription)

        val delivered = migrateViewModel(
            { query ->
                if (query == "kajiya de hajimeru isekai slow life") {
                    listOf(candidate)
                } else {
                    emptyList()
                }
            },
            filterOn = false,
            original,
        ).awaitDelivered()

        delivered.result.map { it.title } shouldBe listOf("Kajiya de Hajimeru Isekai Slow Life")
        delivered.rescuedByDescription shouldBe setOf("catalogo/1")
        seenQueries shouldNotContain "hajimeru kajiya"
        seenQueries shouldNotContain "hajimeru"
        seenQueries shouldNotContain "kajiya de"
        seenQueries shouldNotContain "kajiya"
    }
}

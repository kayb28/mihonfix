package mihon.feature.migration.list.search

import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.MangasPage
import eu.kanade.tachiyomi.source.model.SManga
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

/**
 * Pipeline tests of the bulk-migration engine (the owner's order, 2026-12-12): the
 * engine that used to rate candidates one by one as responses arrived — full-catalogue
 * irrelevants included — now filters each response through the fork.75 criterion
 * (PreRatingFilterPolicy: P6 adaptive quorum + description rescue) BEFORE rating.
 * The scenarios the owner asked to see proven, with counted requests:
 *
 * 1. a big catalogue with 2 survivors: ONLY those 2 are rated (the fork.75 engine
 *    rated the 100), and the pick never leaves the survivors;
 * 2. an exact title survives, califica first and wins the pick;
 * 3. the description rescue keeps saving what P6 drops — the pick carries the strict
 *    marks (matchedByDescription, descriptionScore, not exact) and ONLY shows up when
 *    no title survivor exists; a rescued pick never displaces a title match; the
 *    undecided fetches respect the shared budget; a blank original synopsis fires
 *    not one fetch;
 * 4. the chapter preference itself is a pure policy (ChapterPreferencePolicyTest)
 *    wired by the ViewModel — its selection rules are pinned there.
 *
 * Numbers for the PR, measured here (per title, per source, regular search, the
 * 100-ficha catalogue): search requests 1 -> 1 (unchanged); rated fichas 100 -> 2;
 * description fetches 0 -> 0 (every dropped ficha came decided — a fetched-decided
 * catalogue tops at the shared budget of 6); pick detail fetches: only a survivor
 * can become the pick, so the wrong-pick detail fetch the old flow could buy is gone.
 */
class SmartSourceSearchEnginePrefilterTest {

    /** The fork.75 device-test query: 4 significant tokens, adaptive quorum applies. */
    private val query = "el chico problematico de la torre magica"

    /** The owner's case: the SAME synopsis travels across sources even when the title does not. */
    private val titansDescription =
        "Siglos atrás, la humanidad fue casi exterminada por los titan y sobrevivió tras " +
            "muros gigantes. Cuando uno colosal los atraviesa, Eren Jaeger jura expulsarlos."

    /** An unrelated work's synopsis: decided for free, never rescues. */
    private val basketballDescription =
        "Hanamichi Sakuragi, un estudiante problemático, descubre el baloncesto y la " +
            "disciplina del deporte en equipo del instituto Shohoku."

    private val exactTitle = "El Chico Problemático de la Torre Mágica"

    private fun entry(number: Int, mangaTitle: String, description: String? = null): SManga =
        SManga.create().apply {
            url = "catalogo/$number"
            title = mangaTitle
            this.description = description
        }

    /**
     * The 100-ficha catalogue: the work's own title, a 2-whole-word-hit survivor and 98
     * irrelevants entering on ONE generic word («chico»/«torre»/«magica») — the fork.75
     * device leak. All decided: their descriptions came with the response.
     */
    private fun bigCatalogue(): List<SManga> {
        val irrelevant = (1..98).map { i ->
            when (i % 3) {
                0 -> entry(i, "El Chico Arriba $i", basketballDescription)
                1 -> entry(i, "La Torre Dorada $i", basketballDescription)
                else -> entry(i, "Magica Academia $i", basketballDescription)
            }
        }
        return listOf(
            entry(99, exactTitle, titansDescription),
            entry(100, "El Chico Problematico", titansDescription),
        ) + irrelevant
    }

    /** A mockk source answering with [catalogue]; the counters feed the PR numbers. */
    private fun fakeSource(catalogue: List<SManga>, searchCalls: AtomicInteger): Source {
        val source = mockk<Source>()
        every { source.id } returns 1L
        every { source.name } returns "Fuente Traductora"
        every { source.getFilterList() } returns FilterList()
        coEvery { source.getSearchManga(any(), any(), any()) } answers {
            searchCalls.incrementAndGet()
            MangasPage(catalogue, false)
        }
        return source
    }

    private fun engine() = SmartSourceSearchEngine(extraSearchParams = null)

    // --------------------------------------------------------------- scenario 1

    @Test
    fun `big catalogue - only the two P6 survivors are rated and the pick stays inside them`() =
        runTest {
            val searchCalls = AtomicInteger(0)
            val rated = AtomicInteger(0)

            val pool = ExposedEngine().pool(
                searchAction = {
                    searchCalls.incrementAndGet()
                    bigCatalogue()
                },
                queries = listOf(query),
                calculateDistance = {
                    rated.incrementAndGet()
                    0.5
                },
                originalDescription = titansDescription,
            )

            // The pipeline's own accounting: 1 search, 100 answered, 2 rated — the
            // fork.75 engine rated all 100 (the counted «before» below).
            searchCalls.get() shouldBe 1
            rated.get() shouldBe 2
            pool.entries shouldHaveSize 2
            pool.entries.map { it.entry.title } shouldContainExactly listOf(exactTitle, "El Chico Problematico")
            pool.rescued shouldBe emptyList()
        }

    @Test
    fun `the old path rated the whole catalogue - the counted before for the PR`() = runTest {
        val rated = AtomicInteger(0)
        val entries = ExposedEngine().legacyEntries(
            searchAction = { bigCatalogue() },
            queries = listOf(query),
            calculateDistance = {
                rated.incrementAndGet()
                0.5
            },
        )
        // Same catalogue, same query, the pre-pipeline flow: every ficha paid a rating.
        rated.get() shouldBe 100
        entries.size shouldBe 100
    }

    // --------------------------------------------------------------- scenario 2

    @Test
    fun `an exact title survives, califica first and wins the pick`() = runTest {
        val poolSearchCalls = AtomicInteger(0)
        val searchCalls = AtomicInteger(0)
        val source = fakeSource(bigCatalogue(), searchCalls)
        val rated = AtomicInteger(0)

        val pool = ExposedEngine().pool(
            searchAction = {
                poolSearchCalls.incrementAndGet()
                bigCatalogue()
            },
            queries = listOf(query),
            calculateDistance = {
                rated.incrementAndGet()
                // The real rating: the exact title is the strongest survivor.
                if (it.title == exactTitle) 0.97 else 0.5
            },
            originalDescription = null,
        )
        // Califica first: it tops the rated survivors…
        pool.entries.maxByOrNull { it.distance }!!.entry.title shouldBe exactTitle

        // …and it wins the pick through the exact pass (author agrees, so the M1
        // «no evidence» mark does not apply).
        val pick = engine().regularSearch(
            source = source,
            title = query,
            currentUrl = "biblioteca/original",
            currentAuthor = "Autor Original",
            currentGenres = listOf("Fantasia"),
            originalDescription = titansDescription,
        )
        poolSearchCalls.get() shouldBe 1
        searchCalls.get() shouldBe 1
        pick!!.isExactTitle shouldBe true
        pick.similarity shouldBe 1.0
        pick.exactUnverified shouldBe false
        pick.matchedByDescription shouldBe false
        pick.manga.title shouldBe exactTitle
    }

    // --------------------------------------------------------------- scenario 3

    @Test
    fun `a description rescue pick is marked and only appears when the title found nothing`() =
        runTest {
            val searchCalls = AtomicInteger(0)
            val fetchCalls = AtomicInteger(0)
            // The rescue case: a translated listing P6 drops (no query token in the
            // title) carrying the original's synopsis — decided, no fetch needed.
            val catalogue = listOf(entry(1, "El Guardian Final Del Sello", titansDescription))
            val source = fakeSource(catalogue, searchCalls)

            val pick = engine().regularSearch(
                source = source,
                title = query,
                currentUrl = "biblioteca/original",
                currentAuthor = "Autor Original",
                originalDescription = titansDescription,
                fetchDescription = { _, _ ->
                    fetchCalls.incrementAndGet()
                    titansDescription
                },
            )
            pick!!.matchedByDescription shouldBe true
            pick.isExactTitle shouldBe false
            pick.isSingleResult shouldBe false
            pick.descriptionScore!! shouldBe 1.0
            // The 0.9 x score convention of a description-decided pick.
            pick.similarity shouldBe 0.9
            // Decided by the response itself: not one fetch.
            fetchCalls.get() shouldBe 0

            // The strict displacement rule: one title survivor exists — the rescue
            // never competes with it, the pick is the title's.
            val withSurvivor = listOf(
                entry(1, "El Guardian Final Del Sello", titansDescription),
                entry(2, exactTitle, titansDescription),
            )
            val pickWithTitleSurvivor = engine().regularSearch(
                source = fakeSource(withSurvivor, searchCalls),
                title = query,
                currentUrl = "biblioteca/original",
                currentAuthor = "Autor Original",
                originalDescription = titansDescription,
                fetchDescription = { _, _ ->
                    fetchCalls.incrementAndGet()
                    titansDescription
                },
            )
            pickWithTitleSurvivor!!.matchedByDescription shouldBe false
            pickWithTitleSurvivor.manga.title shouldBe exactTitle
        }

    @Test
    fun `undecided rescues pay fetches within the shared budget and a blank synopsis pays none`() =
        runTest {
            val searchCalls = AtomicInteger(0)
            val fetchCalls = AtomicInteger(0)
            // 10 dropped fichas with NO description in the response: the rescue may
            // fetch only while the shared budget (6 per source-search) lasts, and only
            // the one hiding the original's synopsis rescues.
            val catalogue = (1..10).map { i -> entry(i, "Irrelevante Numero $i") }
            val source = fakeSource(catalogue, searchCalls)

            val pick = engine().regularSearch(
                source = source,
                title = query,
                currentUrl = "biblioteca/original",
                currentAuthor = "Autor Original",
                originalDescription = titansDescription,
                fetchDescription = { _, url ->
                    fetchCalls.incrementAndGet()
                    if (url == "catalogo/1") titansDescription else null
                },
            )
            fetchCalls.get() shouldBe 6
            pick!!.matchedByDescription shouldBe true
            pick.descriptionScore!! shouldBe 1.0

            // Blank original synopsis: every pair floors at 0.0, the rescue returns
            // before firing a single fetch — the row reports NotFound.
            val blankPick = engine().regularSearch(
                source = fakeSource(catalogue, searchCalls),
                title = query,
                currentUrl = "biblioteca/original",
                currentAuthor = "Autor Original",
                originalDescription = null,
                fetchDescription = { _, _ ->
                    fetchCalls.incrementAndGet()
                    titansDescription
                },
            )
            blankPick shouldBe null
            fetchCalls.get() shouldBe 6
        }

    @Test
    fun `a single relevant result is rated like any other and an irrelevant one is filtered`() =
        runTest {
            val searchCalls = AtomicInteger(0)
            val rated = AtomicInteger(0)
            val single = listOf(entry(1, exactTitle, titansDescription))

            val pool = ExposedEngine().pool(
                searchAction = {
                    searchCalls.incrementAndGet()
                    single
                },
                queries = listOf(query),
                calculateDistance = {
                    rated.incrementAndGet()
                    0.9
                },
                originalDescription = null,
            )
            // Single query, single (relevant) candidate: since the fix of 2026-12-17
            // it is RATED like any other candidate — the flag only records that the
            // source returned exactly one result; the distance is the rating's, not
            // the legacy auto-accept's 1.0 of office.
            rated.get() shouldBe 1
            pool.entries.single().isSingleResult shouldBe true
            pool.entries.single().distance shouldBe 0.9

            // The same single ficha, but irrelevant (no query token in the title,
            // no synopsis to rescue): the filter comes BEFORE the rating, so it
            // never surfaces as an "only result" the user would have to dismiss —
            // and it is never rated either.
            val irrelevant = listOf(entry(1, "El Guardian Final Del Sello"))
            val emptyPool = ExposedEngine().pool(
                searchAction = { irrelevant },
                queries = listOf(query),
                calculateDistance = {
                    rated.incrementAndGet()
                    0.9
                },
                originalDescription = null,
            )
            emptyPool.entries shouldBe emptyList()
            emptyPool.rescued shouldBe emptyList()
            rated.get() shouldBe 1
        }

    // --------------------------------------------------------------- scenario 4: the single result, really scored (fix 2026-12-17)

    @Test
    fun `a single result with an unrelated title scores below the threshold and is not picked`() =
        runTest {
            val searchCalls = AtomicInteger(0)
            // The device case of the 2026-12-17 selection report: the source answers
            // with exactly one result — a DIFFERENT work that shares one distinctive
            // title word («demonio»), so P6 lets it through to the rating. Unscored,
            // the legacy auto-accept made it this source's pick at 1.0 and the bulk
            // selector crowned it; really scored (≈0.21) it never reaches the table.
            val catalogue = listOf(entry(1, "Susurros del demonio"))
            val source = fakeSource(catalogue, searchCalls)

            val pick = engine().regularSearch(
                source = source,
                title = "El gran demonio venerable ha regresado",
                currentUrl = "",
                currentAuthor = null,
                originalDescription = null,
            )
            pick shouldBe null
        }

    @Test
    fun `a single result with the searched title is picked with its real perfect score`() = runTest {
        val searchCalls = AtomicInteger(0)
        val catalogue = listOf(entry(1, "Reino Eterno"))
        val source = fakeSource(catalogue, searchCalls)

        val pick = engine().regularSearch(
            source = source,
            title = "Reino Eterno",
            currentUrl = "",
            currentAuthor = null,
            originalDescription = null,
        )
        pick!!.manga.title shouldBe "Reino Eterno"
        pick.similarity shouldBe 1.0
        pick.isSingleResult shouldBe true
        // The cross-source circumstance of the bulk pass: no exact pass runs
        // (currentUrl is the empty sentinel), so the win is the real 1.0 — the
        // flag says «título exacto» only for the matcher pass.
        pick.isExactTitle shouldBe false
    }

    // --------------------------------------------------------------- scenario 5: raw-query rescue (fork.86)

    /** The fork.85 case title: the clean query drops the period glued to «Espada». */
    private val rawTitle = "El Despertar de la Espada. Viento y Nubes"
    private val cleanTitle = "El Despertar de la Espada Viento y Nubes"

    /** A mockk source answering per query string; every query it sees is recorded. */
    private fun querySource(
        queriesSeen: CopyOnWriteArrayList<String>,
        handler: (String) -> List<SManga>,
    ): Source {
        val source = mockk<Source>()
        every { source.id } returns 1L
        every { source.name } returns "Fuente Traductora"
        every { source.getFilterList() } returns FilterList()
        coEvery { source.getSearchManga(any(), any(), any()) } answers {
            val query = secondArg<String>()
            queriesSeen += query
            MangasPage(handler(query), false)
        }
        return source
    }

    @Test
    fun `clean query answered with zero results - the raw title rescues the source`() = runTest {
        val queriesSeen = CopyOnWriteArrayList<String>()
        val source = querySource(queriesSeen) { query ->
            when (query) {
                cleanTitle -> emptyList()
                rawTitle -> listOf(entry(1, rawTitle, titansDescription))
                else -> emptyList()
            }
        }

        val pick = engine().regularSearch(
            source = source,
            title = rawTitle,
            currentUrl = "biblioteca/original",
            currentAuthor = "Autor Original",
            originalDescription = titansDescription,
        )

        // Clean first, raw only after the zero: exactly two requests, in that order.
        queriesSeen shouldBe listOf(cleanTitle, rawTitle)
        pick!!.manga.title shouldBe rawTitle
        pick.isExactTitle shouldBe true
    }

    @Test
    fun `clean query answered with results - the raw title is never sent`() = runTest {
        val queriesSeen = CopyOnWriteArrayList<String>()
        val source = querySource(queriesSeen) { query ->
            when (query) {
                cleanTitle -> listOf(entry(1, cleanTitle, titansDescription))
                rawTitle -> listOf(entry(2, rawTitle, titansDescription))
                else -> emptyList()
            }
        }

        val pick = engine().regularSearch(
            source = source,
            title = rawTitle,
            currentUrl = "biblioteca/original",
            currentAuthor = "Autor Original",
            originalDescription = titansDescription,
        )

        queriesSeen shouldBe listOf(cleanTitle)
        pick!!.manga.title shouldBe cleanTitle
    }

    @Test
    fun `a failed clean query is not a zero answer - the raw title is not sent either`() = runTest {
        val queriesSeen = CopyOnWriteArrayList<String>()
        val source = querySource(queriesSeen) { query ->
            when (query) {
                cleanTitle -> throw RuntimeException("source down")
                else -> listOf(entry(1, rawTitle, titansDescription))
            }
        }

        val pick = engine().regularSearch(
            source = source,
            title = rawTitle,
            currentUrl = "biblioteca/original",
            currentAuthor = "Autor Original",
            originalDescription = titansDescription,
        )

        queriesSeen shouldBe listOf(cleanTitle)
        pick shouldBe null
    }

    @Test
    fun `the manual options pass rescues with the raw title on a zero answer too`() = runTest {
        val queriesSeen = CopyOnWriteArrayList<String>()
        val source = querySource(queriesSeen) { query ->
            when (query) {
                cleanTitle -> emptyList()
                rawTitle -> listOf(entry(1, rawTitle, titansDescription))
                else -> emptyList()
            }
        }

        val result = engine().regularSearchOptions(
            source = source,
            title = rawTitle,
            currentUrl = "biblioteca/original",
            currentAuthor = "Autor Original",
            originalDescription = titansDescription,
        )

        queriesSeen shouldBe listOf(cleanTitle, rawTitle)
        result.options shouldHaveSize 1
        result.options.single().scored.manga.title shouldBe rawTitle
        result.autoPick!!.manga.title shouldBe rawTitle
    }

    // --------------------------------------------------------------- harness

    /**
     * Exposes the protected pool machinery so the tests can count ratings and assert
     * the survivors WITHOUT going through the pick: the pipeline's contract lives at
     * the pool level; the pick scenarios above go through the public API.
     */
    private class ExposedEngine : SmartSourceSearchEngine(extraSearchParams = null) {
        suspend fun pool(
            searchAction: SearchAction<SManga>,
            queries: List<String>,
            calculateDistance: suspend (SManga) -> Double,
            originalDescription: String?,
        ): RankedPool<SManga> = filteredRankedCandidates(
            searchAction = searchAction,
            queries = queries,
            calculateDistance = calculateDistance,
            description = { it.description },
            originalDescription = originalDescription,
        )

        suspend fun legacyEntries(
            searchAction: SearchAction<SManga>,
            queries: List<String>,
            calculateDistance: suspend (SManga) -> Double,
        ): List<SearchEntry<SManga>> = rankedCandidates(searchAction, queries, calculateDistance)
    }
}

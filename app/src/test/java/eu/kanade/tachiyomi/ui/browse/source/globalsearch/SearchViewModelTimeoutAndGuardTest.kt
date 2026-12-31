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
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import io.kotest.matchers.types.shouldBeInstanceOf
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import tachiyomi.core.common.preference.InMemoryPreferenceStore
import tachiyomi.data.source.SourceDescriptionFetcher
import tachiyomi.domain.manga.interactor.GetManga
import tachiyomi.domain.manga.interactor.NetworkToLocalManga
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.source.service.SourceManager
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicInteger

/**
 * Unit tests for the fork.92 migrar-uno fixes in [SearchViewModel]:
 *  1. Queued sources do not time out before acquiring a search slot.
 *  2. Timeout messages expose `source.name` and keep `"timed out"`.
 *  3. Calling `search()` while the same run is still active (`lastSearchCompleted == false`)
 *     does not cancel or restart it (even after `items` has been populated).
 *  4. Calling `search(force = true)` relaunches the search.
 *
 * These tests run on `runBlocking`, NOT `runTest`: the production search job
 * rides `Dispatchers.IO` (real time), while `runTest`'s virtual clock
 * fast-forwards every `withTimeout(5_000)` wait instantly — the CI of the
 * first version of this file failed all four tests with
 * `TimeoutCancellationException: Timed out after 5s of _virtual_
 * (kotlinx.coroutines.test) time` without the run ever settling.
 * Real time keeps the waits honest.
 */
class SearchViewModelTimeoutAndGuardTest {

    private val preferenceStore = InMemoryPreferenceStore()
    private val preferences = SourcePreferences(preferenceStore)

    @BeforeEach
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        preferences.enabledLanguages.set(setOf("es"))
        preferences.filterIrrelevantSearchResults.set(false)
    }

    @AfterEach
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private class TestSearchViewModel(
        override val searchParallelism: Int,
        override val sourceSearchTimeoutMs: Long,
        sourcePreferences: SourcePreferences,
        sourceManager: SourceManager,
        networkToLocalManga: NetworkToLocalManga,
        preferenceStore: InMemoryPreferenceStore,
    ) : SearchViewModel(
        sourcePreferences = sourcePreferences,
        sourceManager = sourceManager,
        extensionManager = mockk<ExtensionManager>(relaxed = true),
        networkToLocalManga = networkToLocalManga,
        getManga = mockk<GetManga>(relaxed = true),
        preferences = sourcePreferences,
        sourceHealthStore = SourceHealthStore(preferenceStore),
        descriptionFetcher = SourceDescriptionFetcher(),
        networkHelper = mockk<NetworkHelper>(relaxed = true),
    )

    private fun fakeSource(
        id: Long,
        name: String,
        searchAction: suspend (Int, String, FilterList) -> MangasPage,
    ): Source {
        val source = mockk<Source>()
        every { source.id } returns id
        every { source.name } returns name
        every { source.lang } returns "es"
        every { source.supportsLatest } returns false
        every { source.getFilterList() } returns FilterList()
        coEvery { source.getSearchManga(any(), any(), any()) } coAnswers {
            searchAction(firstArg(), secondArg(), thirdArg())
        }
        coEvery { source.getMangaUpdate(any(), any(), any(), any()) } returns
            SMangaUpdate(SManga.create(), emptyList())
        return source
    }

    private fun buildVm(
        sources: List<Source>,
        parallelism: Int = 2,
        timeoutMs: Long = 250L,
    ): TestSearchViewModel {
        preferences.pinnedSources.set(sources.map { it.id.toString() }.toSet())

        val sourceManager = mockk<SourceManager>()
        every { sourceManager.sources } returns MutableStateFlow(sources)
        coEvery { sourceManager.getAll() } returns sources
        coEvery { sourceManager.get(any()) } answers {
            val id = firstArg<Long>()
            sources.firstOrNull { it.id == id }
        }
        coEvery { sourceManager.getOrStub(any()) } answers {
            val id = firstArg<Long>()
            sources.first { it.id == id }
        }
        coEvery { sourceManager.getOnlineSources() } returns emptyList()
        coEvery { sourceManager.getStubSources() } returns emptyList()

        val networkToLocalManga = mockk<NetworkToLocalManga>()
        coEvery { networkToLocalManga.invoke(any<List<Manga>>()) } answers { firstArg() }

        return TestSearchViewModel(
            searchParallelism = parallelism,
            sourceSearchTimeoutMs = timeoutMs,
            sourcePreferences = preferences,
            sourceManager = sourceManager,
            networkToLocalManga = networkToLocalManga,
            preferenceStore = preferenceStore,
        )
    }

    private fun mangaPage(title: String): MangasPage = MangasPage(
        listOf(
            SManga.create().apply {
                url = "/manga/${title.lowercase().replace(" ", "-")}"
                this.title = title
            },
        ),
        false,
    )

    @Test
    fun `queued sources do not time out before acquiring a slot`() = runBlocking {
        val sources = (1L..4L).map { id ->
            fakeSource(id = id, name = "Fuente $id") { _, _, _ ->
                // Each source takes 150ms < 300ms timeout, but with parallelism=1
                // total wall time is ~600ms > 300ms.
                delay(150L)
                mangaPage("Resultado $id")
            }
        }
        val vm = buildVm(sources = sources, parallelism = 1, timeoutMs = 300L)
        vm.updateSearchQuery("Apocalipsis")
        vm.search()

        val finalState = withTimeout(5_000L) {
            vm.state.first { it.engineReportReady }
        }
        finalState.items.size shouldBe 4
        finalState.items.values.forEach { result ->
            result.shouldBeInstanceOf<SearchItemResult.Success>()
            result.isEmpty shouldBe false
        }
    }

    @Test
    fun `timeout exception includes source name and keeps timed out`() = runBlocking {
        val sourceId = 6640774652905814341L
        val sourceName = "Ranoa Scan"
        val source = fakeSource(id = sourceId, name = sourceName) { _, _, _ ->
            delay(2_000L)
            mangaPage("Nunca llega")
        }
        val vm = buildVm(sources = listOf(source), parallelism = 1, timeoutMs = 100L)
        vm.updateSearchQuery("Apocalipsis")
        vm.search()

        val finalState = withTimeout(5_000L) {
            vm.state.first { it.engineReportReady }
        }
        val error = finalState.items.values.single().shouldBeInstanceOf<SearchItemResult.Error>()
        error.throwable.shouldBeInstanceOf<TimeoutException>()
        val message = error.throwable.message.orEmpty()
        message shouldContain sourceName
        message shouldContain "timed out"
        message shouldNotContain sourceId.toString()
    }

    @Test
    fun `repeated search while run is active does not cancel or restart it`() = runBlocking {
        val calls = AtomicInteger(0)
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val source = fakeSource(id = 1L, name = "Lenta") { _, _, _ ->
            calls.incrementAndGet()
            started.complete(Unit)
            release.await()
            mangaPage("Ok")
        }
        val vm = buildVm(sources = listOf(source), parallelism = 1, timeoutMs = 5_000L)
        vm.updateSearchQuery("Apocalipsis")
        vm.search()

        withTimeout(5_000L) { started.await() }
        // Wait until items has been populated and the epoch refreshed.
        withTimeout(5_000L) { vm.state.first { it.items.isNotEmpty() } }

        // Duplicate call while the first run is still active (lastSearchCompleted == false).
        vm.search()
        delay(100L)
        calls.get() shouldBe 1

        release.complete(Unit)
        val finalState = withTimeout(5_000L) {
            vm.state.first { it.engineReportReady }
        }
        calls.get() shouldBe 1
        finalState.items.values.single().shouldBeInstanceOf<SearchItemResult.Success>()
    }

    @Test
    fun `forced search relaunches after completed run`() = runBlocking {
        val calls = AtomicInteger(0)
        val source = fakeSource(id = 1L, name = "Rapida") { _, _, _ ->
            val n = calls.incrementAndGet()
            mangaPage("Resultado $n")
        }
        val vm = buildVm(sources = listOf(source), parallelism = 1, timeoutMs = 5_000L)
        vm.updateSearchQuery("Apocalipsis")
        vm.search()

        withTimeout(5_000L) { vm.state.first { it.engineReportReady } }
        calls.get() shouldBe 1

        // Non-forced call after completion is deduplicated by A-11.
        vm.search()
        delay(100L)
        calls.get() shouldBe 1

        // Forced call relaunches and runs the source again.
        vm.search(force = true)
        withTimeout(5_000L) { vm.state.first { it.engineReportReady } }
        calls.get() shouldBe 2
    }
}

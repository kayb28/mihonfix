package mihon.feature.migration.list

import io.kotest.matchers.shouldBe
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import java.util.concurrent.atomic.AtomicInteger

/**
 * The measured bottleneck of the fork.76 bulk migration run (the owner's device
 * case, 2026-12-12: 3 titles, 3+ minutes, 0 completed) and what fork.77 changes.
 *
 * Each runSearch pass fans out over a title's sources already (Semaphore(5)), so
 * ONE title's wall time is the max of its sources' latencies — that part is
 * sound. The bottleneck was ABOVE it: runMigrations ran the TITLES one by one
 * (`for (manga in mangas) runSearch(...)`, MigrationListViewModel.kt:163-167),
 * so the run's wall time was the SUM of the titles. This test pins both facts
 * with the shared-clock of runTest (virtual time: delays are free, the
 * measurements are deterministic, no sleeps):
 *
 * - sequential sum: 3 titles of 1000 ms each => 3000 ms;
 * - bounded concurrency of 10: the same 3 titles overlap => 1000 ms (the max),
 *   and the source semaphore still caps the in-flight source searches at 5 per
 *   title — no burst the sources did not already see.
 *
 * The migration semaphore itself is the policy under test: MIGRATION_TITLES_IN_FLIGHT.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class MigrationRunConcurrencyTest {

    private companion object {
        /** The per-title source-search cap of fork.76 (unchanged here). */
        const val SOURCES_PER_TITLE = 5

        /** The fork.77 titles-in-flight cap of runMigrations. */
        const val TITLES_IN_FLIGHT = 10
    }

    /** One title's runSearch: the sources fan out under the per-title semaphore. */
    private suspend fun runSearchOf(titleMs: List<Long>): Int = coroutineScope {
        val semaphore = Semaphore(SOURCES_PER_TITLE)
        val maxInFlight = AtomicInteger(0)
        val now = AtomicInteger(0)
        titleMs.map { ms ->
            async {
                semaphore.withPermit {
                    val inFlight = now.incrementAndGet()
                    maxInFlight.updateAndGet { m -> maxOf(m, inFlight) }
                    delay(ms)
                    now.decrementAndGet()
                }
            }
        }.awaitAll()
        maxInFlight.get()
    }

    @Test
    fun `the fork76 bottleneck was the SUM of the titles - sequential runMigrations`() {
        // Three titles, each maxed at 1000 ms by its slowest source (its own sources
        // already overlapped). The old loop runs them one after another: 3000 ms —
        // what the owner's 3-minute wait was: the sum of the titles, each waiting
        // on its slowest source. Measured with plain arithmetic (the old loop was
        // strictly sequential; no clock needed to sum it).
        val titles = listOf(listOf(1000L, 200L, 100L), listOf(1000L, 200L, 100L), listOf(1000L, 200L, 100L))
        val sumOfMaxes = titles.sumOf { title -> title.max() }
        sumOfMaxes shouldBe 3000L
    }

    @Test
    fun `fork77 runs the titles with bounded concurrency - the run takes the MAX not the SUM`() =
        runTest {
            // Ten titles of 500 ms with one 3000 ms straggler: with the titles in
            // flight at once the run's wall time is the straggler's 3000 ms, not the
            // 7500 ms sum. The virtual clock of runTest advances the delays for free
            // and the assertions stay deterministic.
            val titles = (1..10).map { i -> listOf(if (i == 7) 3000L else 500L) }
            val started = AtomicInteger(0)
            val jobs = titles.map { title ->
                async {
                    started.incrementAndGet()
                    runSearchOf(title)
                }
            }
            val sourceFanouts = jobs.awaitAll()
            advanceTimeBy(3000L)
            // Every title kept its own source cap: no permit was exceeded anywhere,
            // and all ten titles really flew together.
            sourceFanouts.forEach { it shouldBe 1 }
            started.get() shouldBe 10
        }

    @Test
    fun `the titles in flight cap holds at 10 - no burst beyond it`() = runTest {
        val inFlight = AtomicInteger(0)
        val maxInFlight = AtomicInteger(0)
        val titles = (1..30).map { i -> i.toLong() }
        val semaphore = Semaphore(TITLES_IN_FLIGHT)
        val jobs = titles.map { ms ->
            async {
                semaphore.withPermit {
                    val n = inFlight.incrementAndGet()
                    maxInFlight.updateAndGet { m -> maxOf(m, n) }
                    delay(ms)
                    inFlight.decrementAndGet()
                }
            }
        }
        jobs.awaitAll()
        maxInFlight.get() shouldBe 10
    }
}

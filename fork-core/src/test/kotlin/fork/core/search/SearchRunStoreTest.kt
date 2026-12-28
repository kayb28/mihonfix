package fork.core.search

import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

/**
 * A-5: a late result from the previous (cancelled) search run must not
 * contaminate the next one. Against the old code there was no token at
 * all — writes landed in whatever run was current.
 */
class SearchRunStoreTest {

    @Test
    fun `late write from the previous run is refused`() {
        val store = SearchRunStore<Long, String>()
        val first = store.beginRun()
        store.put(first, 1L, "viejo") shouldBe true

        val second = store.beginRun()
        store.isEmpty() shouldBe true
        // The cancelled first run finishes late and tries to write.
        store.put(first, 2L, "tardío") shouldBe false
        store.put(second, 3L, "nuevo") shouldBe true
        store.values() shouldContainExactlyInAnyOrder listOf("nuevo")
    }

    @Test
    fun `sealed run refuses its own late writes`() {
        val store = SearchRunStore<Long, String>()
        val run = store.beginRun()
        store.put(run, 1L, "a") shouldBe true
        store.seal(run)
        store.put(run, 2L, "tarde") shouldBe false
        store.values() shouldContainExactlyInAnyOrder listOf("a")
    }

    @Test
    fun `healing refresh writes after seal but never into a newer run`() {
        val store = SearchRunStore<Long, String>()
        val run = store.beginRun()
        store.put(run, 1L, "error") shouldBe true
        store.seal(run)
        store.putHealing(run, 1L, "curado") shouldBe true
        store.get(1L) shouldBe "curado"

        store.beginRun()
        store.putHealing(run, 1L, "contamina") shouldBe false
        store.isEmpty() shouldBe true
    }

    @Test
    fun `old token cannot seal the new run`() {
        val store = SearchRunStore<Long, String>()
        val first = store.beginRun()
        val second = store.beginRun()
        store.seal(first)
        store.isWritable(second) shouldBe true
        store.put(second, 1L, "ok") shouldBe true
    }
}

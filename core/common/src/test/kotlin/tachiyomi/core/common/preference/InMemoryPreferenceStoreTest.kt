package tachiyomi.core.common.preference

import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeSameInstanceAs
import org.junit.jupiter.api.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class InMemoryPreferenceStoreTest {

    @Test
    fun `same key returns the same shared preference`() {
        val store = InMemoryPreferenceStore()
        val first = store.getBoolean("flag", false)
        val second = store.getBoolean("flag", false)

        first shouldBeSameInstanceAs second

        first.set(true)
        second.get() shouldBe true
        store.getAll() shouldBe mapOf("flag" to true)

        first.delete()
        first.isSet() shouldBe false
        second.isSet() shouldBe false
        first.get() shouldBe false
        second.get() shouldBe false
        store.getAll() shouldBe emptyMap<String, Any>()
    }

    @Test
    fun `seeded preference is shared and mutable`() {
        val seed = InMemoryPreferenceStore.InMemoryPreference("flag", true, false)
        val store = InMemoryPreferenceStore(sequenceOf(seed))

        store.getBoolean("flag", false) shouldBeSameInstanceAs seed
        store.getBoolean("flag", false).get() shouldBe true

        store.getBoolean("flag", false).set(false)
        store.getBoolean("flag", false).get() shouldBe false
    }

    @Test
    fun `concurrent access to a shared preference is safe`() {
        val store = InMemoryPreferenceStore()
        val threads = 8
        val iterations = 200
        val executor = Executors.newFixedThreadPool(threads)
        val start = CountDownLatch(1)

        try {
            val futures = (0 until threads).map { index ->
                executor.submit {
                    start.await()
                    repeat(iterations) {
                        val preference = store.getBoolean("flag", false)
                        preference.set(index % 2 == 0)
                        preference.get()
                        store.getAll()
                    }
                }
            }
            start.countDown()
            futures.forEach { it.get(10, TimeUnit.SECONDS) }
        } finally {
            executor.shutdownNow()
        }

        val preference = store.getBoolean("flag", false)
        preference.set(true)
        store.getBoolean("flag", false).get() shouldBe true

        preference.delete()
        store.getBoolean("flag", false).isSet() shouldBe false
        store.getBoolean("flag", false).get() shouldBe false
    }
}

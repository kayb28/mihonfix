package fork.core.network

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

/**
 * Rule-set tests of the per-source domain override, moved with the store decisions to
 * :fork-core (T-15.5, one of the three escalated migrations of ADR-001). Assertions are
 * the SAME contracts the core/common DomainOverrideTest has always pinned (D1 CRUD +
 * P8-fix2 twins), driven here through an in-memory map port — the upstream PreferenceStore
 * adapter keeps its own end-to-end test in core/common, unchanged.
 */
class DomainOverrideRuleStoreTest {

    private class MapPort {
        val map = linkedMapOf<String, String>()
        val store = DomainOverrideRuleStore(loadRules = { map.toMap() }, saveRules = { next ->
            map.clear()
            map.putAll(next)
        })
    }

    private fun store() = MapPort().store

    // ---------------------------------------------------------------- D1

    @Test
    fun `D1 rules are created, edited and deleted`() {
        val s = store()
        s.rules() shouldBe emptyMap()

        s.upsert(DomainOverrideRule(fromHost = "old.example", toHost = "new.example"))
        s.rules() shouldBe mapOf(
            "old.example" to "new.example",
            "www.old.example" to "www.new.example",
        )

        // edit = same fromHost, new toHost
        s.upsert(DomainOverrideRule(fromHost = "old.example", toHost = "newer.example"))
        s.rules() shouldBe mapOf(
            "old.example" to "newer.example",
            "www.old.example" to "www.newer.example",
        )

        s.delete("old.example")
        s.rules() shouldBe emptyMap()
    }

    // ---------------------------------------------------------------- P8 fixes (auditoría PR #18)

    @Test
    fun `P8-fix2 upsert creates the automatic www_ twin of the rule`() {
        val s = store()
        s.upsert(DomainOverrideRule(fromHost = "old.example", toHost = "new.example"))
        s.targetFor("old.example") shouldBe "new.example"
        s.targetFor("www.old.example") shouldBe "www.new.example"
    }

    @Test
    fun `P8-fix2 the twin keeps a toHost that already has www_`() {
        val s = store()
        s.upsert(DomainOverrideRule(fromHost = "old.example", toHost = "www.new.example"))
        s.targetFor("www.old.example") shouldBe "www.new.example"
        s.targetFor("old.example") shouldBe "www.new.example"
    }

    @Test
    fun `P8-fix2 delete removes both variants of the pair`() {
        val s = store()
        s.upsert(DomainOverrideRule(fromHost = "old.example", toHost = "new.example"))
        s.delete("old.example")
        s.targetFor("old.example") shouldBe null
        s.targetFor("www.old.example") shouldBe null
        s.rules() shouldBe emptyMap()
    }

    @Test
    fun `P8-fix2 a rule given with www_ gets the bare twin, no third variant`() {
        val s = store()
        s.upsert(DomainOverrideRule(fromHost = "www.old.example", toHost = "www.new.example"))
        s.targetFor("www.old.example") shouldBe "www.new.example"
        s.targetFor("old.example") shouldBe "new.example"
        // exactly two entries: no "www.www…" or repeated variants
        s.rules().size shouldBe 2
    }

    @Test
    fun `P8-fix2 editing one variant rewrites both entries of the pair`() {
        val s = store()
        s.upsert(DomainOverrideRule(fromHost = "old.example", toHost = "new.example"))
        s.upsert(DomainOverrideRule(fromHost = "old.example", toHost = "newer.example"))
        s.targetFor("old.example") shouldBe "newer.example"
        s.targetFor("www.old.example") shouldBe "www.newer.example"
        s.rules().size shouldBe 2
    }

    @Test
    fun `D1 matching is exact-host, case-insensitive`() {
        val s = store()
        s.upsert(DomainOverrideRule(fromHost = "old.example", toHost = "new.example"))
        // exact match (case-insensitive, as HttpUrl normalizes hosts)
        s.targetFor("old.example") shouldBe "new.example"
        s.targetFor("OLD.example") shouldBe "new.example"
        // the automatic www. twin of the rule DOES match (same content served),
        // but other subdomains and unrelated hosts do NOT
        s.targetFor("www.old.example") shouldBe "www.new.example"
        s.targetFor("cdn.old.example") shouldBe null
        s.targetFor("notold.example") shouldBe null
        s.targetFor("new.example") shouldBe null
    }

    // ---------------------------------------------------------------- port (T-15.5)

    @Test
    fun `port saveRules is the ONLY write path - the caller's storage stays the truth`() {
        val port = MapPort()
        port.store.upsert(DomainOverrideRule(fromHost = "a.example", toHost = "b.example"))
        // The write went through the port: the map IS the storage, nothing else exists.
        port.map shouldBe mapOf(
            "a.example" to "b.example",
            "www.a.example" to "www.b.example",
        )
    }
}

class DomainOverrideRuleStoreConcurrencyTest {

    @Test
    fun `A29-22 concurrent upserts of distinct hosts lose no rule`() {
        val port = object {
            val map = linkedMapOf<String, String>()
        }
        val store = DomainOverrideRuleStore(
            loadRules = { port.map.toMap() },
            saveRules = { next ->
                port.map.clear()
                port.map.putAll(next)
            },
        )
        val pool = java.util.concurrent.Executors.newFixedThreadPool(8)
        val done = java.util.concurrent.CountDownLatch(40)
        repeat(40) { i ->
            pool.execute {
                store.upsert(DomainOverrideRule(fromHost = "old$i.example", toHost = "new$i.example"))
                done.countDown()
            }
        }
        done.await()
        pool.shutdown()
        store.rules().size shouldBe 80
    }
}

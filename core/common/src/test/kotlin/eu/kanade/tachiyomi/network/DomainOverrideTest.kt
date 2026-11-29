package eu.kanade.tachiyomi.network

import fork.core.network.DomainOverrideRule
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import tachiyomi.core.common.preference.InMemoryPreferenceStore

/**
 * Store tests for the per-source domain override (PROMPT 8, behavior D1) — the
 * persistence contract: CRUD + exact-host, case-insensitive matching. The DECISION
 * tests (D2-D7) moved to :fork-core with the decisions themselves (T-15.10 pilot);
 * assertions unchanged there, unchanged here.
 */
class DomainOverrideTest {

    private fun store(): DomainOverrideStore = DomainOverrideStore(InMemoryPreferenceStore())

    // ---------------------------------------------------------------- D1

    @Test
    fun `D1 rules are created, edited and deleted`() {
        val s = store()
        s.rules() shouldBe emptyMap()

        s.upsert(DomainOverrideRule(fromHost = "old.example", toHost = "new.example"))
        s.rules() shouldBe mapOf("old.example" to "new.example")

        // edit = same fromHost, new toHost
        s.upsert(DomainOverrideRule(fromHost = "old.example", toHost = "newer.example"))
        s.rules() shouldBe mapOf("old.example" to "newer.example")

        s.delete("old.example")
        s.rules() shouldBe emptyMap()
    }

    @Test
    fun `D1 matching is exact-host, case-insensitive`() {
        val s = store()
        s.upsert(DomainOverrideRule(fromHost = "old.example", toHost = "new.example"))
        // exact match (case-insensitive, as HttpUrl normalizes hosts)
        s.targetFor("old.example") shouldBe "new.example"
        s.targetFor("OLD.example") shouldBe "new.example"
        // subdomains and unrelated hosts do NOT match
        s.targetFor("www.old.example") shouldBe null
        s.targetFor("notold.example") shouldBe null
        s.targetFor("new.example") shouldBe null
    }
}

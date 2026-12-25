package fork.core.network

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class UserAgentRuleStoreTest {

    private class MapPort {
        val map = linkedMapOf<String, String>()
        val store = UserAgentRuleStore(
            loadRules = { map.toMap() },
            saveRules = { next ->
                map.clear()
                map.putAll(next)
            },
        )
    }

    private fun store() = MapPort().store

    @Test
    fun `rules are created, edited and deleted`() {
        val s = store()
        s.rules() shouldBe emptyMap()

        s.upsert("site.example", "CustomUA/1.0")
        s.rules() shouldBe mapOf("site.example" to "CustomUA/1.0")

        s.upsert("site.example", "CustomUA/2.0")
        s.rules() shouldBe mapOf("site.example" to "CustomUA/2.0")

        s.delete("site.example")
        s.rules() shouldBe emptyMap()
    }

    @Test
    fun `matching is exact-host and case-insensitive without www twin`() {
        val s = store()
        s.upsert("Example.COM", "DesktopUA")

        s.userAgentFor("example.com") shouldBe "DesktopUA"
        s.userAgentFor("EXAMPLE.COM") shouldBe "DesktopUA"
        s.userAgentFor("www.example.com") shouldBe null
        s.userAgentFor("cdn.example.com") shouldBe null
        s.userAgentFor("notexample.com") shouldBe null
        s.rules().size shouldBe 1
    }

    @Test
    fun `userAgent is stored verbatim including json after trimming`() {
        val s = store()
        val jsonUa = """{"ua":"Mozilla/5.0","platform":"Linux"}"""
        s.upsert("api.example", "  $jsonUa  ")
        s.userAgentFor("api.example") shouldBe jsonUa
    }

    @Test
    fun `saving blank userAgent deletes the existing rule`() {
        val s = store()
        s.upsert("site.example", "CustomUA/1.0")
        s.upsert("site.example", "   ")
        s.rules() shouldBe emptyMap()
        s.userAgentFor("site.example") shouldBe null
    }

    @Test
    fun `port saveRules is the only write path`() {
        val port = MapPort()
        port.store.upsert("a.example", "UA-A")
        port.map shouldBe mapOf("a.example" to "UA-A")
    }
}

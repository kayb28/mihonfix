package fork.core.network

import fork.core.network.BridgeMessagePolicy.Decision
import fork.core.network.BridgeMessagePolicy.Origin
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

/**
 * P5 (auditoría Situs, bloque G): the full table — legitimate keyed abort
 * works, bare «fail» from the page world or with a wrong key never does,
 * the isolated bridge behaves as before, fetch JSON is untouched.
 */
class BridgeMessagePolicyTest {

    private val key = "s3cr3t-key"

    @Test
    fun `keyed challenge events abort from any origin`() {
        for (origin in Origin.entries) {
            BridgeMessagePolicy.classify("fail|$key", key, origin) shouldBe Decision.Abort("fail")
            BridgeMessagePolicy.classify("interactiveBegin|$key", key, origin) shouldBe
                Decision.Abort("interactiveBegin")
        }
    }

    @Test
    fun `bare challenge events abort only from the isolated world`() {
        BridgeMessagePolicy.classify("fail", key, Origin.ISOLATED_WORLD) shouldBe
            Decision.Abort("fail")
        BridgeMessagePolicy.classify("interactiveBegin", key, Origin.ISOLATED_WORLD) shouldBe
            Decision.Abort("interactiveBegin")
        // Forged from page code through the delivery bridge: never.
        BridgeMessagePolicy.classify("fail", key, Origin.PAGE_WORLD) shouldBe Decision.Ignore
        BridgeMessagePolicy.classify("interactiveBegin", key, Origin.PAGE_WORLD) shouldBe
            Decision.Ignore
        // Unkeyed on the legacy all-frames bridge: never.
        BridgeMessagePolicy.classify("fail", key, Origin.LEGACY) shouldBe Decision.Ignore
    }

    @Test
    fun `wrong key never aborts`() {
        for (origin in Origin.entries) {
            BridgeMessagePolicy.classify("fail|wrong-key", key, origin) shouldBe Decision.Ignore
            BridgeMessagePolicy.classify("fail|", key, origin) shouldBe Decision.Ignore
        }
    }

    @Test
    fun `fetch data and blanks are untouched`() {
        val json = """{"key":"$key","type":"headers","status":200}"""
        for (origin in Origin.entries) {
            BridgeMessagePolicy.classify(json, key, origin) shouldBe Decision.Fetch
            BridgeMessagePolicy.classify(null, key, origin) shouldBe Decision.Ignore
            BridgeMessagePolicy.classify("  ", key, origin) shouldBe Decision.Ignore
        }
    }
}

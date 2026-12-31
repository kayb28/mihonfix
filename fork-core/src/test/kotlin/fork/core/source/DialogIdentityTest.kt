package fork.core.source

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class DialogIdentityTest {
    @Test fun `late host for A never lands on B`() {
        DialogIdentity.shouldApply(2L, 1L) shouldBe false
        DialogIdentity.shouldApply(1L, 1L) shouldBe true
        DialogIdentity.shouldApply(null, 1L) shouldBe false
    }

    @Test fun `host validation`() {
        DialogIdentity.isValidHost("example.com") shouldBe true
        DialogIdentity.isValidHost("https://example.com/x") shouldBe false
        DialogIdentity.isValidHost("") shouldBe false
        DialogIdentity.isValidHost("a..b") shouldBe false
    }

    @Test fun `ipv6 group counting`() {
        DialogIdentity.isValidHost("1:2:3:4:5:6:7::8") shouldBe false
        DialogIdentity.isValidHost("1:2:3:4:5:6:192.168.0.1") shouldBe true
        DialogIdentity.isValidHost("::192.168.0.1:5") shouldBe false
        DialogIdentity.isValidHost("::1") shouldBe true
    }
}

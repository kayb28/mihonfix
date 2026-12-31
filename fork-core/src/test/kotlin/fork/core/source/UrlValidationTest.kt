package fork.core.source

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class UrlValidationTest {
    @Test fun `only http urls with host open`() {
        UrlValidation.isOpenableHttpUrl("https://example.com/store") shouldBe true
        UrlValidation.isOpenableHttpUrl("javascript:alert(1)") shouldBe false
        UrlValidation.isOpenableHttpUrl("not a url") shouldBe false
        UrlValidation.isOpenableHttpUrl(null) shouldBe false
        UrlValidation.isOpenableHttpUrl("https://") shouldBe false
    }

    @Test fun `bracket and port are strict`() {
        UrlValidation.isOpenableHttpUrl("https://[::1/path") shouldBe false
        UrlValidation.isOpenableHttpUrl("https://[::1]:8443/x") shouldBe true
        UrlValidation.isOpenableHttpUrl("https://example.com:+80/x") shouldBe false
        UrlValidation.isOpenableHttpUrl("https://example.com:0/x") shouldBe false
        UrlValidation.isOpenableHttpUrl("https://example.com:65536/x") shouldBe false
    }
}

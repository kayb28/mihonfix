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
}

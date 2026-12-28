package mihon.feature.migration.repair

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

/** FIJO-238-01: sefos audit corrections on PR #238. */
class RepairFix238Test {
    @Test
    fun `yoon keeps the y on two-letter bases`() {
        Romanizer.romanize("きょ") shouldBe "kyo"
        Romanizer.romanize("にゃ") shouldBe "nya"
        Romanizer.romanize("しゃ") shouldBe "sha"
        Romanizer.romanize("ちゃ") shouldBe "cha"
        Romanizer.romanize("じゃ") shouldBe "ja"
    }

    @Test
    fun `sokuon before shi doubles the s`() {
        Romanizer.romanize("いっしょ") shouldBe "issho"
        Romanizer.romanize("まっちゃ") shouldBe "matcha"
    }

    @Test
    fun `iteration mark repeats the romanization`() {
        Romanizer.romanize("さ々") shouldBe "sasa"
    }

    @Test
    fun `particles read wa and e after kanji`() {
        Romanizer.romanize("私は") shouldBe "私wa"
        Romanizer.romanize("東京へ") shouldBe "東京e"
        Romanizer.romanize("はな") shouldBe "hana"
    }

    @Test
    fun `surname first with compound given name is one author`() {
        MetadataMatcher.normalizeAuthors("Doe, John Ronald") shouldBe setOf("john ronald doe")
        MetadataMatcher.normalizeAuthors("Doe, John Ronald, Smith, Jane Ann") shouldBe
            setOf("john ronald doe", "jane ann smith")
        MetadataMatcher.normalizeAuthors("John Doe, Jane Smith") shouldBe
            setOf("john doe", "jane smith")
    }
}

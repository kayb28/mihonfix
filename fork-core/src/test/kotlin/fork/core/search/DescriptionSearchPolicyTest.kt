package fork.core.search

import fork.core.search.DescriptionSearchPolicy.DescriptionSearchMode
import io.kotest.matchers.comparables.shouldBeGreaterThanOrEqualTo
import io.kotest.matchers.comparables.shouldBeLessThan
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

/**
 * Behavior tests for the description-search policy: the three modes must keep P6
 * intact (TITLE), only rescue (TITLE_OR_DESCRIPTION) or replace the title criterion
 * (DESCRIPTION), and a description pair is strong by similarity (≥ 0.6) or by shared
 * distinctive anchors (≥ 4).
 *
 * fork.75 (device test 2026-12-11, fork.74): Spanish function words counted as
 * anchors — two UNRELATED Spanish synopses gather 4 shared «anchors» trivially
 * («siempre», «donde», «aunque»…), which let 6 irrelevant candidates ride the
 * description rescue in the migration search. The anchors now exclude the ES/PT
 * generic lists, so the pairs below must hold: generic words alone never anchor,
 * proper names still do.
 */
class DescriptionSearchPolicyTest {

    @Test
    fun `modeFromName parses known modes and falls back to TITLE`() {
        DescriptionSearchPolicy.modeFromName("TITLE") shouldBe DescriptionSearchMode.TITLE
        DescriptionSearchPolicy.modeFromName("TITLE_OR_DESCRIPTION") shouldBe
            DescriptionSearchMode.TITLE_OR_DESCRIPTION
        DescriptionSearchPolicy.modeFromName("DESCRIPTION") shouldBe DescriptionSearchMode.DESCRIPTION
        DescriptionSearchPolicy.modeFromName(null) shouldBe DescriptionSearchMode.TITLE
        DescriptionSearchPolicy.modeFromName("BOGUS") shouldBe DescriptionSearchMode.TITLE
    }

    @Test
    fun `TITLE mode is P6 exactly`() {
        DescriptionSearchPolicy.isRelevant("naruto", "Naruto", null, DescriptionSearchMode.TITLE) shouldBe true
        DescriptionSearchPolicy.isRelevant("naruto", "One Piece", null, DescriptionSearchMode.TITLE) shouldBe false
        // Even a matching description does not rescue in TITLE mode.
        DescriptionSearchPolicy.isRelevant(
            "naruto",
            "One Piece",
            "Naruto Uzumaki trains hard to become the greatest ninja of his village",
            DescriptionSearchMode.TITLE,
        ) shouldBe false
    }

    @Test
    fun `TITLE_OR_DESCRIPTION rescues on the description and never drops what P6 keeps`() {
        // Title match stays, whatever the description says.
        DescriptionSearchPolicy.isRelevant(
            "naruto",
            "Naruto",
            null,
            DescriptionSearchMode.TITLE_OR_DESCRIPTION,
        ) shouldBe true
        // Title miss + description hit rescues.
        DescriptionSearchPolicy.isRelevant(
            "ninja village",
            "One Piece",
            "Naruto Uzumaki trains hard to become the greatest ninja of his hidden village",
            DescriptionSearchMode.TITLE_OR_DESCRIPTION,
        ) shouldBe true
        // Title miss + description miss drops.
        DescriptionSearchPolicy.isRelevant(
            "ninja village",
            "One Piece",
            "A pirate crew sails the grand line in search of the greatest treasure",
            DescriptionSearchMode.TITLE_OR_DESCRIPTION,
        ) shouldBe false
    }

    @Test
    fun `DESCRIPTION mode ignores the title`() {
        DescriptionSearchPolicy.isRelevant(
            "pirates treasure",
            "Naruto",
            "A pirate crew sails the grand line in search of the greatest treasure",
            DescriptionSearchMode.DESCRIPTION,
        ) shouldBe true
        DescriptionSearchPolicy.isRelevant(
            "pirates treasure",
            "One Piece",
            "Naruto Uzumaki trains hard to become the greatest ninja of his village",
            DescriptionSearchMode.DESCRIPTION,
        ) shouldBe false
    }

    @Test
    fun `a single-word query never decides by description`() {
        DescriptionSearchPolicy.matchesDescription(
            "naruto",
            "Naruto Uzumaki trains hard to become the greatest ninja of his hidden village",
        ) shouldBe false
        // In DESCRIPTION mode a single-word query falls back to the title.
        DescriptionSearchPolicy.isRelevant(
            "naruto",
            "Naruto",
            "Some unrelated description about pirates and treasure hunting",
            DescriptionSearchMode.DESCRIPTION,
        ) shouldBe true
        DescriptionSearchPolicy.isRelevant(
            "naruto",
            "One Piece",
            "Naruto Uzumaki trains hard to become the greatest ninja of his village",
            DescriptionSearchMode.DESCRIPTION,
        ) shouldBe false
    }

    @Test
    fun `the tightening keeps the description rescue intact - but a description-only hit never decides`() {
        // The rescue still works for queries with two significant tokens (fork.74:
        // both survive the 4-letter bar): title miss + description hit rescues.
        DescriptionSearchPolicy.isRelevant(
            "ninja village",
            "One Piece",
            "Naruto Uzumaki trains hard to become the greatest ninja of his hidden village",
            DescriptionSearchMode.TITLE_OR_DESCRIPTION,
        ) shouldBe true
        // But a description that shares only the 3-letter words of the query («one»,
        // «man») never rescues: «one punch man» has ONE significant token («punch»),
        // and a single token never decides by description — a description-only hit
        // never auto-selects. The relevant title survives via the TITLE criterion.
        DescriptionSearchPolicy.matchesDescription(
            "one punch man",
            "He is a hero for fun: one punch is all it takes to win any fight, says the man",
        ) shouldBe false
        DescriptionSearchPolicy.isRelevant(
            "one punch man",
            "One Piece",
            "He is a hero for fun: one punch is all it takes to win any fight, says the man",
            DescriptionSearchMode.TITLE_OR_DESCRIPTION,
        ) shouldBe false
        // DESCRIPTION mode with the same query falls back to the title (one
        // significant token): the relevant title stays, the title-miss drops.
        DescriptionSearchPolicy.isRelevant(
            "one punch man",
            "One Punch Man",
            "A pirate crew sails the grand line in search of the greatest treasure",
            DescriptionSearchMode.DESCRIPTION,
        ) shouldBe true
        DescriptionSearchPolicy.isRelevant(
            "one punch man",
            "One Piece",
            "He is a hero for fun: one punch is all it takes to win any fight, says the man",
            DescriptionSearchMode.DESCRIPTION,
        ) shouldBe false
    }

    @Test
    fun `AUD20-13b a token fragment inside a longer word no longer rescues`() {
        // «star» rides inside «starting»: the old substring containment rescued on
        // that fragment alone. Whole-word matching needs a real hit — with three
        // effective tokens the quorum needs two hits or one distinctive hit.
        DescriptionSearchPolicy.matchesDescription(
            "star wars pirates",
            "A starting lineup of rookies plays the season opener at the old stadium grounds",
        ) shouldBe false
        // Two whole-word hits rescue, as before.
        DescriptionSearchPolicy.matchesDescription(
            "ninja village scroll",
            "Naruto Uzumaki trains hard to become the greatest ninja of his hidden village",
        ) shouldBe true
        // One distinctive whole-word hit (≥ 7 letters) also rescues under the quorum.
        DescriptionSearchPolicy.matchesDescription(
            "problematico torre magica",
            "Un chico problematico llega a la ciudad y cambia la vida de todos para siempre",
        ) shouldBe true
    }

    @Test
    fun `AUD20-13c the Levenshtein input is capped - divergence past the cap does not lower the score`() {
        // Both synopses share their first 1_000+ normalized characters and diverge
        // only in the tail: scored on the capped prefix they are identical (1.0);
        // on the full text the divergent tails would drag the similarity below 1.
        val sharedOpening = "the hunter walks the long road home through the dark forest ".repeat(25)
        val left = sharedOpening + "alpha omega unique ending of the first telling"
        val right = sharedOpening + "zeta theta completely different closing of the second"
        DescriptionSearchPolicy.descriptionScore(left, right) shouldBe 1.0
    }

    @Test
    fun `a query without significant tokens cannot decide`() {
        DescriptionSearchPolicy.matchesDescription("de el", "anything at all") shouldBe true
        DescriptionSearchPolicy.matchesDescription("", "anything at all") shouldBe true
    }

    @Test
    fun `a blank or too-short description cannot match`() {
        DescriptionSearchPolicy.matchesDescription("pirates treasure", null) shouldBe false
        DescriptionSearchPolicy.matchesDescription("pirates treasure", "") shouldBe false
        DescriptionSearchPolicy.matchesDescription("pirates treasure", "short text") shouldBe false
    }

    @Test
    fun `generic words alone never match a description`() {
        DescriptionSearchPolicy.matchesDescription(
            "the story world",
            "A story about the world and a young hero who saves it from darkness",
        ) shouldBe false
    }

    @Test
    fun `commonTokens finds the tokens shared by most of the page`() {
        val docs = listOf(
            "Read the great adventure of Mihon online in high quality",
            "Mihon returns in a new adventure read online today",
            "A pirate crew sails the grand line read online",
        )
        val common = DescriptionSearchPolicy.commonTokens(docs)
        // «the» no longer counts: with the fork.74 4-letter bar a 3-letter token can
        // neither rescue (never significant) nor be boilerplate — inert on both sides.
        common shouldBe setOf("read", "online", "adventure", "mihon")
        DescriptionSearchPolicy.commonTokens(listOf("only one description here")) shouldBe emptySet()
        DescriptionSearchPolicy.commonTokens(emptyList()) shouldBe emptySet()
    }

    @Test
    fun `commonTokens do not rescue a result`() {
        val docs = listOf(
            "Read the great adventure of Mihon online in high quality",
            "Mihon returns in a new adventure read online today",
        )
        val common = DescriptionSearchPolicy.commonTokens(docs)
        DescriptionSearchPolicy.matchesDescription(
            "mihon adventure",
            "Read the great adventure of Mihon online in high quality",
            common,
        ) shouldBe false
    }

    @Test
    fun `identical descriptions score 1 and unrelated ones stay below the threshold`() {
        val text = "Jinwoo, a weak hunter in Seoul, receives a mysterious power that lets him level up"
        DescriptionSearchPolicy.descriptionScore(text, text) shouldBe 1.0
        DescriptionSearchPolicy.descriptionScore(text, null) shouldBe 0.0
        DescriptionSearchPolicy.descriptionScore(null, text) shouldBe 0.0
        DescriptionSearchPolicy.descriptionScore("", text) shouldBe 0.0
        DescriptionSearchPolicy.descriptionScore(
            "Jinwoo, a weak hunter in Seoul, receives a mysterious power that lets him level up",
            "A pirate crew sails the grand line in search of the greatest treasure ever hidden",
        ) shouldBeLessThan 0.6
    }

    @Test
    fun `shared anchors make a reworded pair strong even with low wording similarity`() {
        val source = "Jinwoo, a weak hunter in Seoul, receives the System, a mysterious power " +
            "that lets him level up and command a shadow army against the Monarch of Shadows."
        val candidate = "In another city, a boy named Jinwoo discovers the System while hunting " +
            "in Seoul; the Monarch of Shadows sends his shadow army to stop the hunter " +
            "from leveling up."
        DescriptionSearchPolicy.sharedAnchors(source, candidate) shouldBeGreaterThanOrEqualTo 4
        DescriptionSearchPolicy.isDescriptionStrong(source, candidate) shouldBe true
        DescriptionSearchPolicy.descriptionScore(source, candidate) shouldBeGreaterThanOrEqualTo 0.6
    }

    @Test
    fun `transliterate lets romanized names anchor a pair that otherwise shares nothing`() {
        val korean = "진우 and 해인 hunt in 서울 with 성진 and 유진, facing the 군주 of 그림자"
        val romanized = "Jinwoo and Haein travel to Seoul with Sungjin and Yujin to defeat Gunju, lord of Geurimja"
        val romanize: (String) -> String = { text ->
            mapOf(
                "진우" to "Jinwoo",
                "해인" to "Haein",
                "성진" to "Sungjin",
                "유진" to "Yujin",
                "군주" to "Gunju",
                "그림자" to "Geurimja",
                "서울" to "Seoul",
            ).entries.fold(text) { acc, (from, to) -> acc.replace(from, to) }
        }
        // Without romanization the Korean names are too short to anchor and the
        // wording differs, so the pair is not strong…
        DescriptionSearchPolicy.isDescriptionStrong(korean, romanized) shouldBe false
        // …but romanized, the seven shared names anchor it.
        DescriptionSearchPolicy.sharedAnchors(korean, romanized, romanize) shouldBeGreaterThanOrEqualTo 4
        DescriptionSearchPolicy.isDescriptionStrong(korean, romanized, romanize) shouldBe true
    }

    // ----------------- the fork.75 device-test leak, closed (ES/PT generic anchors)

    @Test
    fun `two distinct Spanish synopses sharing only function words no longer anchor a pair`() {
        // The fork.74 device test: 6 irrelevant candidates rode the migration
        // description rescue because Spanish function words counted as anchors —
        // gathering 4 («siempre», «donde», «aunque» + any fourth) was trivial. With
        // the ES/PT lists those words stop anchoring, so an unrelated pair sharing
        // ONLY them stays below the threshold. «piensa» (the one shared word OUTSIDE
        // the lists) is a single anchor: not enough, and the wording similarity of
        // two different synopses is far from 0.6.
        val source = "Un aprendiz de magia domina el fuego, siempre elige donde " +
            "entrenar, aunque su hermana piensa que el viaje es demasiado largo."
        val candidate = "Una heredera del reino teme a los dragones, siempre decide " +
            "donde esconderse, aunque su hermano piensa que la guerra terminara pronto."
        DescriptionSearchPolicy.sharedAnchors(source, candidate) shouldBeLessThan 4
        DescriptionSearchPolicy.isDescriptionStrong(source, candidate) shouldBe false
    }

    @Test
    fun `two Spanish synopses of the same work with shared proper names still rescue`() {
        // The strict rule survives the tightening: a reworded synopsis that shares
        // the work's PROPER NAMES (Aria, Ashmaka, Velmor) and its specific nouns
        // (aprendiz, sello, guardian) anchors well past 4 — «donde» being generic
        // now does not take anything away from the pair.
        val source = "Aria, la nueva aprendiz de la Torre de Ashmaka, descubre que " +
            "el sello de Velmor contiene al guardian milenario."
        val candidate = "La aprendiz Aria sube a la Torre de Ashmaka, donde el sello " +
            "de Velmor despierta al guardian que dormia bajo la ciudad."
        DescriptionSearchPolicy.sharedAnchors(source, candidate) shouldBeGreaterThanOrEqualTo 4
        DescriptionSearchPolicy.isDescriptionStrong(source, candidate) shouldBe true
    }

    // ----------------- the 2026-12-15 device case: the anchor floor needs names

    @Test
    fun `two unrelated long Spanish synopses sharing ordinary words but no names do not floor`() {
        // The device case of 2026-12-15 (the inverted-mechanism test, both
        // rounds): «El gran demonio venerable ha regresado» was auto-picked as
        // «The Family Circus» at 81 % because the two long Spanish synopses
        // share 4 ordinary anchors (familiar, murio, trabajo, anos) and the
        // floor crowned them. They share NO proper name — Zhang Yi and the
        // Antiguo Continente Inmortal on one side, Bil Keane and Jeff on the
        // other — so the floor must not fire: the pair is not strong.
        val source = "Zhang Yi fue un adolescente trágico: tuvo que vender su " +
            "propiedad familiar y su padre murio de cancer, con exceso de " +
            "trabajo hasta la muerte. Años despues transmigro al Antiguo " +
            "Continente Inmortal y se convirtio en un dios demonio temido."
        val candidate = "La tira refleja los momentos calidos de una familia: " +
            "Bil Keane se baso en el circo familiar de su propia familia y en " +
            "sus hijos verdaderos. Jeff trabajo durante años con su padre " +
            "hasta que este murio, y la familia siguio dibujando la tira."
        DescriptionSearchPolicy.sharedAnchors(source, candidate) shouldBeGreaterThanOrEqualTo 4
        DescriptionSearchPolicy.sharedNameAnchors(source, candidate) shouldBeLessThan 2
        DescriptionSearchPolicy.isDescriptionStrong(source, candidate) shouldBe false
        DescriptionSearchPolicy.descriptionScore(source, candidate) shouldBeLessThan 0.6
    }

    @Test
    fun `a cross-language pair sharing proper names still floors`() {
        // The floor's reason to exist: the same work described in another
        // language, where the wording shares almost nothing but the names
        // (Zhang Yi, Velmor, Ashmaka) survive verbatim, capitalized in both.
        val source = "El joven Zhang Yi llego a Velmor y desperto al guardian " +
            "del sello de Ashmaka durante la noche eterna del reino caido."
        val candidate = "The young Zhang Yi arrived in Velmor and woke the " +
            "guardian of the Ashmaka seal during the eternal night of the " +
            "fallen kingdom."
        DescriptionSearchPolicy.sharedAnchors(source, candidate) shouldBeGreaterThanOrEqualTo 4
        DescriptionSearchPolicy.sharedNameAnchors(source, candidate) shouldBeGreaterThanOrEqualTo 2
        DescriptionSearchPolicy.isDescriptionStrong(source, candidate) shouldBe true
        DescriptionSearchPolicy.descriptionScore(source, candidate) shouldBeGreaterThanOrEqualTo 0.6
    }
}

package fork.core.search

import com.aallam.similarity.NormalizedLevenshtein

/**
 * Description search (the user's request: descriptions stay the same across sources
 * much more than titles, which sometimes change language). A pure decision — no
 * Android, no I/O — that extends the P6 title filter ([SearchRelevancePolicy]) in
 * three modes:
 *
 * - [DescriptionSearchMode.TITLE] (default): P6 exactly — the title decides.
 * - [DescriptionSearchMode.TITLE_OR_DESCRIPTION]: a superset that only rescues —
 *   a result P6 keeps is always kept; a result P6 drops is kept when its description
 *   matches the query. It never discards what P6 would conserve.
 * - [DescriptionSearchMode.DESCRIPTION]: the title criterion is replaced — only the
 *   description decides. A one-word query can never decide by description (too many
 *   false positives), so it falls back to the title instead of emptying the list.
 *
 * Browse matching ([matchesDescription]) is whole-word token matching, P6-style:
 * significant query tokens (not genre boilerplate, not shared by most of the page)
 * must appear in the description AS WHOLE WORDS, under the same adaptive quorum
 * as the title rule — from [SearchRelevancePolicy.QUORUM_TOKENS] effective tokens
 * on, two hits or one distinctive hit (AUD20-#13b: the old substring containment
 * let ONE fragment ride inside a longer word — «star» inside «starting» rescued
 * by itself). Migration pair scoring
 * ([descriptionScore]) is the [MetadataMatcher]-calibrated rule: normalized-Levenshtein
 * similarity ≥ [DESCRIPTION_SIMILARITY_THRESHOLD] or at least
 * [DESCRIPTION_ANCHORS_THRESHOLD] shared distinctive anchors (proper names, places,
 * powers — the words that survive a language change). The anchor floor only
 * applies when the shared anchors include at least
 * [DESCRIPTION_NAME_ANCHORS_THRESHOLD] NAME anchors — shared anchors that are
 * written capitalized mid-text in BOTH descriptions (proper names, places,
 * powers) or shared kanji bigrams. Test build (owner's order, 2026-12-15):
 * the floor used to fire on any 4 shared long words, so two long synopses in
 * the SAME language sharing ordinary vocabulary («familiar», «murió»,
 * «trabajo», «años» — the device case «El gran demonio venerable ha
 * regresado» → «The Family Circus», 81 %) crowned an unrelated work. A pair
 * with no shared name has not proven it is the same work, however many
 * ordinary words it shares.
 */
object DescriptionSearchPolicy {

    enum class DescriptionSearchMode {
        TITLE,
        TITLE_OR_DESCRIPTION,
        DESCRIPTION,
    }

    /** Preference key for the mode enum (persisted by name via PreferenceStore.getEnum). */
    const val PREFERENCE_KEY = "browse_description_search_mode"

    /** A description pair is strong when its similarity reaches this (MetadataMatcher-calibrated). */
    const val DESCRIPTION_SIMILARITY_THRESHOLD = 0.6

    /** …or when it shares at least this many distinctive anchors. */
    const val DESCRIPTION_ANCHORS_THRESHOLD = 4

    /**
     * …of which at least this many must be NAME anchors (capitalized mid-text
     * in both descriptions, or kanji bigrams) for the anchor floor to apply.
     */
    const val DESCRIPTION_NAME_ANCHORS_THRESHOLD = 2

    /** Shorter descriptions carry too little signal to decide anything. */
    const val MIN_DESCRIPTION_LENGTH = 40

    /** AUD20-#13c: cap on each side of the pairwise Levenshtein (see descriptionScore). */
    private const val MAX_LEVENSHTEIN_INPUT_LENGTH = 1_000

    /** Tokens present in at least this share of a page's descriptions are page boilerplate. */
    private const val COMMON_TOKEN_SHARE_NUMERATOR = 3
    private const val COMMON_TOKEN_SHARE_DENOMINATOR = 5

    /** Anchors are tokens of at least this length; longer ones are whole sentences. */
    private const val MIN_ANCHOR_LENGTH = 4
    private const val MAX_ANCHOR_LENGTH = 24

    fun modeFromName(name: String?): DescriptionSearchMode =
        DescriptionSearchMode.entries.firstOrNull { it.name == name } ?: DescriptionSearchMode.TITLE

    /**
     * The browse (Explorar) decision for one candidate. [commonTokens] are the tokens
     * shared by most of the page's descriptions ([commonTokens]) — page boilerplate
     * that must not rescue a result.
     */
    fun isRelevant(
        query: String,
        title: String,
        description: String?,
        mode: DescriptionSearchMode,
        commonTokens: Set<String> = emptySet(),
    ): Boolean = when (mode) {
        DescriptionSearchMode.TITLE -> SearchRelevancePolicy.isRelevant(query, title)
        DescriptionSearchMode.TITLE_OR_DESCRIPTION ->
            SearchRelevancePolicy.isRelevant(query, title) ||
                matchesDescription(query, description, commonTokens)
        DescriptionSearchMode.DESCRIPTION ->
            if (SearchRelevancePolicy.significantTokens(query).size < 2) {
                // A one-word query can never decide by description; fall back to the
                // title so the list is not emptied.
                SearchRelevancePolicy.isRelevant(query, title)
            } else {
                matchesDescription(query, description, commonTokens)
            }
    }

    /**
     * True when the query's significant tokens match the description. A query with no
     * significant tokens cannot decide (kept); a single-word query never decides by
     * description (too many false positives); a blank or too-short description cannot
     * match; generic words and page-boilerplate tokens never count.
     */
    fun matchesDescription(
        query: String,
        description: String?,
        commonTokens: Set<String> = emptySet(),
    ): Boolean {
        val tokens = SearchRelevancePolicy.significantTokens(query)
        if (tokens.isEmpty()) return true
        if (tokens.size == 1) return false
        val normalized = description?.normalize() ?: return false
        if (normalized.length < MIN_DESCRIPTION_LENGTH) return false
        val effective = tokens - GENERIC_WORDS - commonTokens
        if (effective.isEmpty()) return false
        // AUD20-#13b: whole words only, under the title rule's adaptive quorum
        // (SearchRelevancePolicy.isRelevant). Substring containment let a single
        // fragment decide — «star» inside «starting» — the same leak fork.73
        // closed for titles; from QUORUM_TOKENS effective tokens on, one generic
        // hit no longer decides either (the fork.75 leak): it takes two hits, or
        // one distinctive hit on a word that names the work.
        val matched = effective.filter { normalized.containsWord(it) }
        return if (effective.size >= SearchRelevancePolicy.QUORUM_TOKENS) {
            matched.size >= 2 || matched.any { it.length >= SearchRelevancePolicy.DISTINCTIVE_TOKEN_LENGTH }
        } else {
            matched.isNotEmpty()
        }
    }

    /**
     * A token hits when the description carries it delimited by non-word
     * characters — a WHOLE WORD, not a mid-word fragment. Same rule (and same
     * CJK tolerance: characters that glue nothing delimit everything) as
     * [SearchRelevancePolicy]'s title matching; duplicated because that one is
     * private to its object.
     */
    private fun String.containsWord(token: String): Boolean {
        var index = indexOf(token)
        while (index >= 0) {
            val boundedBefore = index == 0 || !this[index - 1].isWordChar()
            val boundedAfter = index + token.length >= length || !this[index + token.length].isWordChar()
            if (boundedBefore && boundedAfter) return true
            index = indexOf(token, index + 1)
        }
        return false
    }

    /** ASCII letters and digits — the only characters that glue a Latin word together. */
    private fun Char.isWordChar(): Boolean =
        this in 'a'..'z' || this in 'A'..'Z' || this in '0'..'9'

    /**
     * Migration pair score (0..1) between the library work's description and a
     * candidate's. The Levenshtein similarity, floored at 0.9 when the pair shares
     * enough distinctive anchors even though the wording differs — at least
     * [DESCRIPTION_ANCHORS_THRESHOLD] anchors, of which at least
     * [DESCRIPTION_NAME_ANCHORS_THRESHOLD] must be NAME anchors (see the class
     * doc: ordinary shared vocabulary alone never floors the score). A blank
     * side scores 0.0. [transliterate] romanizes before normalizing (the app
     * passes Romanizer.romanize so a Korean description matches its Latin
     * transcription).
     */
    fun descriptionScore(
        sourceDescription: String?,
        candidateDescription: String?,
        transliterate: (String) -> String = { it },
    ): Double {
        val rawLeft = sourceDescription?.takeIf { it.isNotBlank() }?.let(transliterate) ?: return 0.0
        val rawRight = candidateDescription?.takeIf { it.isNotBlank() }?.let(transliterate) ?: return 0.0
        val left = rawLeft.normalize()
        val right = rawRight.normalize()
        if (left.length < MIN_DESCRIPTION_LENGTH || right.length < MIN_DESCRIPTION_LENGTH) return 0.0
        // AUD20-#13c: the Levenshtein cost is quadratic in the input length and
        // synopses arrive unbounded (a migration pass scores hundreds of pairs);
        // the similarity is computed on the first MAX_LEVENSHTEIN_INPUT_LENGTH
        // normalized characters of each side — a synopsis' identity lives in its
        // opening, and the anchor floor below still reads the full text (set
        // intersections are linear).
        val similarity = NormalizedLevenshtein().similarity(
            left.take(MAX_LEVENSHTEIN_INPUT_LENGTH),
            right.take(MAX_LEVENSHTEIN_INPUT_LENGTH),
        )
        if (similarity >= DESCRIPTION_SIMILARITY_THRESHOLD) return similarity
        return if (sharedAnchors(left, right) >= DESCRIPTION_ANCHORS_THRESHOLD &&
            sharedNameAnchors(rawLeft, rawRight) >= DESCRIPTION_NAME_ANCHORS_THRESHOLD
        ) {
            0.9
        } else {
            similarity
        }
    }

    /** True when [descriptionScore] reaches [DESCRIPTION_SIMILARITY_THRESHOLD]. */
    fun isDescriptionStrong(
        sourceDescription: String?,
        candidateDescription: String?,
        transliterate: (String) -> String = { it },
    ): Boolean =
        descriptionScore(sourceDescription, candidateDescription, transliterate) >= DESCRIPTION_SIMILARITY_THRESHOLD

    /** Distinctive anchors shared by the two descriptions (0 when either side is blank). */
    fun sharedAnchors(
        sourceDescription: String?,
        candidateDescription: String?,
        transliterate: (String) -> String = { it },
    ): Int {
        val left = sourceDescription?.takeIf { it.isNotBlank() }?.let { transliterate(it).normalize() }
            ?: return 0
        val right = candidateDescription?.takeIf { it.isNotBlank() }?.let { transliterate(it).normalize() }
            ?: return 0
        return sharedAnchors(left, right)
    }

    /**
     * The longest distinctive anchor of a description — a proper name to search by when
     * the title shares nothing with the library title. Only tokens of 4–24 letters count:
     * shorter ones are stopwords or two-syllable names, longer ones are whole sentences
     * (CJK text without spaces). Null when the description carries no usable anchor.
     */
    fun longestAnchor(description: String?, transliterate: (String) -> String = { it }): String? {
        val normalized = description?.takeIf { it.isNotBlank() }?.let { transliterate(it).normalize() } ?: return null
        return anchorTokens(normalized)
            .filter { it.length in MIN_ANCHOR_LENGTH..MAX_ANCHOR_LENGTH }
            .maxByOrNull { it.length }
    }

    /**
     * Tokens present in at least 60 % of the page's descriptions — a source whose
     * descriptions all start with the same boilerplate ("Read online…") must not let
     * that boilerplate rescue every result. Needs at least two descriptions.
     */
    fun commonTokens(descriptions: List<String?>): Set<String> {
        val docs = descriptions.mapNotNull { it?.takeIf { d -> d.isNotBlank() }?.normalize() }
        if (docs.size < 2) return emptySet()
        val threshold = (docs.size * COMMON_TOKEN_SHARE_NUMERATOR + COMMON_TOKEN_SHARE_DENOMINATOR - 1) /
            COMMON_TOKEN_SHARE_DENOMINATOR
        val counts = mutableMapOf<String, Int>()
        for (doc in docs) {
            for (token in doc.split(' ').toSet()) {
                if (token.length >= SearchRelevancePolicy.MIN_TOKEN_LENGTH) {
                    counts[token] = (counts[token] ?: 0) + 1
                }
            }
        }
        return counts.filter { it.value >= threshold }.keys
    }

    private fun sharedAnchors(normalizedLeft: String, normalizedRight: String): Int =
        (anchorTokens(normalizedLeft) intersect anchorTokens(normalizedRight)).size

    /** Distinctive NAME anchors shared by the two descriptions (0 when either side is blank). */
    fun sharedNameAnchors(
        sourceDescription: String?,
        candidateDescription: String?,
        transliterate: (String) -> String = { it },
    ): Int {
        val left = sourceDescription?.takeIf { it.isNotBlank() }?.let(transliterate) ?: return 0
        val right = candidateDescription?.takeIf { it.isNotBlank() }?.let(transliterate) ?: return 0
        return sharedNameAnchors(left, right)
    }

    private fun sharedNameAnchors(rawLeft: String, rawRight: String): Int =
        (nameAnchors(rawLeft) intersect nameAnchors(rawRight)).size

    /**
     * NAME anchors of one description, read from its RAW (transliterated, not yet
     * normalized) text: normalized tokens of at least 4 letters, outside the genre
     * boilerplate, that the text itself writes capitalized AWAY from a sentence
     * start — how a synopsis writes a proper name, a place or a power in any of
     * the fork's languages. Sentence-initial capitals are just grammar, so the
     * first token of the text and any token right after `. ! ? …` or a line
     * break never count. Kanji bigrams of the normalized text count too: in CJK
     * text without spaces they are the name fragments (see [anchorTokens]).
     */
    private fun nameAnchors(raw: String): Set<String> {
        val tokens = mutableSetOf<String>()
        var previousEnd = 0
        var isFirst = true
        for (match in LETTER_RUN.findAll(raw)) {
            val gap = raw.substring(previousEnd, match.range.first)
            val sentenceInitial = isFirst || gap.any { it in SENTENCE_ENDINGS || it == '\n' }
            isFirst = false
            previousEnd = match.range.last + 1
            if (sentenceInitial) continue
            val run = match.value
            if (!run.first().isUpperCase()) continue
            val token = run.normalize().stripKoreanParticle()
            if (token.length >= 4 && token !in GENERIC_WORDS) tokens += token
        }
        val normalized = raw.normalize()
        if (normalized.any { it.isKanji() }) {
            for (token in normalized.split(' ')) {
                token.windowed(2).filter { bigram -> bigram.any { it.isKanji() } }.forEach { tokens += it }
            }
        }
        return tokens
    }

    /**
     * Distinctive anchors: normalized tokens of at least 4 letters, outside the genre
     * boilerplate, with trailing Korean particles stripped. CJK text without spaces
     * also contributes its kanji bigrams, so a shared name still anchors (kana-only
     * bigrams are grammar, not names, and are skipped).
     */
    private fun anchorTokens(normalized: String): Set<String> {
        val tokens = mutableSetOf<String>()
        for (raw in normalized.split(' ')) {
            if (raw.isEmpty()) continue
            val token = raw.stripKoreanParticle()
            if (token.length >= 4 && token !in GENERIC_WORDS) tokens += token
            if (token.any { it.isKanji() }) {
                token.windowed(2).filter { bigram -> bigram.any { it.isKanji() } }.forEach { tokens += it }
            }
        }
        return tokens
    }

    private fun Char.isKanji(): Boolean = this in '\u4E00'..'\u9FFF'

    /** Letter runs of a raw description — the units capitalization is read from. */
    private val LETTER_RUN = Regex("\\p{L}+")

    /** Characters after which a capital is grammar (sentence start), not a name. */
    private const val SENTENCE_ENDINGS = ".!?…"

    private fun String.stripKoreanParticle(): String {
        for (particle in KOREAN_PARTICLES) {
            if (endsWith(particle) && length - particle.length >= 2) return dropLast(particle.length)
        }
        return this
    }

    // Longest first, so "에서" strips before "에" and "으로" before "로".
    private val KOREAN_PARTICLES = listOf(
        "에서", "으로", "은", "는", "이", "가", "을", "를", "의", "에", "와", "과", "도", "만", "로",
    )

    /**
     * Genre boilerplate and function words that survive the ≥ 3-letter filter — they
     * appear in most synopses and must never anchor a match on their own. The compact
     * ranking variant: the migration validation gate (MetadataMatcher) keeps its own
     * curated lists.
     *
     * fork.75 (device test 2026-12-11): the Spanish and Portuguese FUNCTION words and
     * synopsis generics below are the owner's enumerated lists, verbatim — the fork.74
     * device test's 6 irrelevant rescues rode Spanish function words counting as
     * anchors («como», «hasta», «desde», «donde»… trivially gathering 4). Some overlap
     * the earlier lists; a Set dedupes, and keeping the lists whole makes the section
     * diffable against the encargo. «torre»/«magica» stay OUT: they were not in the
     * owner's cut. Three-letter entries («muy», «tem», «pai»…) are inert by design —
     * neither an anchor nor a significant token can be that short — and are kept only
     * because the encargo lists them.
     */
    private val GENERIC_WORDS = setOf(
        // English function words
        "the", "and", "for", "with", "from", "that", "this", "when", "after", "before",
        "into", "over", "under", "about", "between", "through", "during", "which", "where",
        "there", "then", "than", "more", "other", "some", "only", "also", "just", "very",
        "back", "will", "have", "has", "are", "was", "were", "its", "his", "her", "their",
        // English synopsis boilerplate
        "story", "world", "life", "love", "girl", "boy", "school", "magic", "power", "battle",
        "king", "hero", "demon", "dragon", "city", "time", "young", "high", "first", "new",
        "dark", "light", "fire", "water", "wind", "heart", "soul", "sword", "knight", "prince",
        "princess", "queen", "empire", "kingdom", "family", "friend", "father", "mother",
        "brother", "sister", "child", "student", "teacher", "master", "lord", "house", "home",
        "night", "dream", "fate", "future", "past", "secret", "truth", "death", "human", "earth",
        "god", "war", "peace", "ability", "skill", "system", "level", "quest", "dungeon",
        "monster", "adventure", "journey", "fantasy", "romance", "comedy", "drama", "action",
        "mystery", "horror", "manga", "manhwa", "manhua", "webtoon", "chapter", "series", "author",
        "online", "free", "english", "spanish", "korean", "chinese", "japanese",
        // Spanish function words
        "con", "por", "para", "que", "esta", "este", "esto", "cuando", "despues", "antes",
        "entre", "sobre", "bajo", "entonces", "pero", "todo", "todos", "mas", "otro", "otros",
        "alguna", "solo", "tambien", "tiene", "fue", "eran",
        // Spanish synopsis boilerplate
        "historia", "mundo", "vida", "amor", "chica", "chico", "escuela", "magia", "poder",
        "batalla", "rey", "heroe", "demonio", "dragon", "ciudad", "tiempo", "hombre", "mujer",
        "joven", "nuevo", "ahora", "puede", "oscuro", "luz", "fuego", "agua", "viento",
        "corazon", "alma", "espada", "caballero", "principe", "princesa", "reina", "imperio",
        "reino", "aldea", "pueblo", "familia", "amigo", "padre", "madre", "hermano", "hermana",
        "nino", "nina", "estudiante", "maestro", "senor", "casa", "hogar", "noche", "manana",
        "sueno", "destino", "futuro", "pasado", "secreto", "verdad", "muerte", "humano", "tierra",
        "dios", "guerra", "paz", "habilidad", "sistema", "nivel", "mision", "mazmorra", "monstruo",
        "aventura", "viaje", "fantasia", "romance", "comedia", "drama", "accion", "misterio",
        "terror", "capitulo", "volumen", "serie", "autor", "leer", "gratis", "ingles", "espanol",
        "coreano", "chino", "japones",
        // Spanish function words — the fork.75 encargo list (device test: the 6 false
        // rescues rode these; duplicates of the section above are inert in a Set)
        "para", "como", "pero", "este", "esta", "esto", "estos", "estas", "todo", "toda",
        "todos", "todas", "otro", "otra", "otros", "otras", "sobre", "entre", "hasta",
        "desde", "donde", "cuando", "quien", "quienes", "tiene", "tienen", "puede", "pueden",
        "hacer", "hace", "sido", "siendo", "tambien", "porque", "aunque", "mientras",
        "despues", "antes", "ahora", "luego", "siempre", "nunca", "muy", "mas", "menos",
        "tanto", "cada", "algo", "nada", "alguien", "nadie", "mismo", "misma", "propio",
        "propia",
        // Spanish synopsis generics — the fork.75 encargo list
        "vida", "mundo", "historia", "chico", "chica", "joven", "magia", "reino", "escuela",
        "amor", "poder", "batalla", "guerra", "ciudad", "tiempo", "noche", "sueno", "destino",
        "secreto", "verdad", "muerte", "humano", "tierra", "corazon", "alma", "espada",
        "caballero", "principe", "princesa", "reina", "imperio", "familia", "amigo", "amiga",
        "padre", "madre", "hermano", "hermana", "hijo", "hija", "estudiante", "maestro",
        "senor", "casa", "hogar", "luz", "oscuridad", "fuego", "agua", "viento", "dragon",
        "demonio", "heroe", "rey", "dios", "diosa",
        // Portuguese function words and synopsis generics — the fork.75 encargo list
        // (equivalents of the Spanish entries; «ate», «tem», «pai», «mae», «irma» are
        // sub-4-letter and inert, kept because the encargo lists them)
        "para", "como", "mas", "este", "esta", "isso", "todo", "toda", "todos", "todas",
        "outro", "outra", "sobre", "entre", "ate", "desde", "onde", "quando", "quem", "tem",
        "pode", "fazer", "tambem", "porque", "embora", "enquanto", "depois", "antes", "agora",
        "sempre", "nunca", "muito", "mais", "menos", "cada", "algo", "nada", "alguem",
        "ninguem", "mesmo", "mesma", "vida", "mundo", "historia", "garoto", "garota", "jovem",
        "magia", "reino", "escola", "amor", "poder", "batalha", "guerra", "cidade", "tempo",
        "noite", "sonho", "destino", "segredo", "verdade", "morte", "humano", "terra",
        "coracao", "alma", "espada", "cavaleiro", "principe", "princesa", "rainha", "imperio",
        "familia", "amigo", "amiga", "pai", "mae", "irmao", "irma", "filho", "filha",
        "estudante", "mestre", "senhor", "casa", "luz", "escuridao", "fogo", "agua", "vento",
        "dragao", "demonio", "heroi", "rei", "deus", "deusa",
    )
}

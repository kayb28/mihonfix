package mihon.feature.migration.repair

import eu.kanade.tachiyomi.source.model.SManga
import fork.core.repair.SoftVetoPolicy
import java.text.Normalizer
import java.util.regex.Pattern

object TitleMatcher {

    private val DIACRITICS_PATTERN = Pattern.compile("\\p{InCombiningDiacriticalMarks}+")

    // \p{Alnum} is a POSIX class: ASCII-only in Java. Kanji, hangul and Cyrillic were therefore
    // stripped as "symbols" — every CJK title normalized to "" and two different series sharing a
    // Latin prefix ("Berserk 冒険" vs "Berserk 記録") collapsed onto the same key and joined as an
    // exact match. Compare against Unicode letters and digits instead, and keep the kana voicing
    // marks U+3099/U+309A that NFD leaves floating (they distinguish ハ/バ/パ, and the diacritics
    // pass above only strips the 0300-036F block, so they arrive here and must survive).
    private val SYMBOLS_PATTERN = Pattern.compile("[^\\p{IsAlphabetic}\\p{IsDigit}\\u3099\\u309A\\s]")
    private val MULTI_SPACE_PATTERN = Pattern.compile("\\s+")
    private val AUTHOR_SPLIT_PATTERN = Pattern.compile("(?i)[,&;]|\\s+y\\s+|\\s+and\\s+")

    /**
     * Normalizes a title:
     * 1. Lowercase and trim
     * 2. Canonical decomposition (NFD)
     * 3. Remove all diacritical marks (tildes, accents)
     * 4. Remove all non-alphanumeric characters (symbols/punctuation)
     * 5. Collapse multiple spaces into a single space and trim
     */
    fun normalize(title: String): String {
        // Bajo 21: fixed locale, and a decimal separator between digits is
        // a separator ("1.0" != "10"), not glue.
        val digitSeparated = title.replace(Regex("(?<=\\d)[.,](?=\\d)"), " ")
            .replace(Regex("\\p{Zs}"), " ")
        val nfd = Normalizer.normalize(
            digitSeparated.lowercase(java.util.Locale.ROOT).trim(),
            Normalizer.Form.NFD,
        )
        val withoutAccents = DIACRITICS_PATTERN.matcher(nfd).replaceAll("")
        val withoutSymbols = SYMBOLS_PATTERN.matcher(withoutAccents).replaceAll("")
        return MULTI_SPACE_PATTERN.matcher(withoutSymbols).replaceAll(" ").trim()
    }

    /**
     * Splits an author string into normalized author names ("A, B & C" / "A y B").
     * Blank or missing authors yield an empty set.
     */
    private fun normalizeAuthors(author: String?): Set<String> {
        if (author.isNullOrBlank()) return emptySet()
        return AUTHOR_SPLIT_PATTERN.split(author)
            .map { normalize(it) }
            .filter { it.isNotBlank() }
            .toSet()
    }

    private fun normalizeGenres(genres: List<String>?): Set<String> {
        return genres.orEmpty()
            .map { normalize(it) }
            .filter { it.isNotBlank() }
            .toSet()
    }

    /**
     * Compatible when either side is unknown (blank); otherwise at least one name must overlap.
     * Same-title different-work entries (remakes, editions) usually share no author.
     */
    private fun isAuthorCompatible(current: Set<String>, candidate: Set<String>): Boolean {
        if (current.isEmpty() || candidate.isEmpty()) return true
        return current.intersect(candidate).isNotEmpty()
    }

    /**
     * Compatible when either side is unknown; otherwise at least one genre must overlap.
     */
    private fun isGenreCompatible(current: Set<String>, candidate: Set<String>): Boolean {
        if (current.isEmpty() || candidate.isEmpty()) return true
        return current.intersect(candidate).isNotEmpty()
    }

    sealed interface MatchResult {
        /**
         * Exactly one candidate has an identical normalized title and a different URL.
         * Author/genre conflicts do NOT block this verdict (fork.86): most sources do
         * not even publish an author and genre labels vary per source, so neither is
         * evidence against an exact-title repair.
         */
        data class AutoAccept(val candidate: SManga) : MatchResult

        /**
         * Exactly one candidate has an identical normalized title and a different URL, and
         * NO author/genre evidence exists on either side to back the decision with (M1).
         * The match is still OFFERED — [candidate] travels in the result — but callers must
         * not use it for unattended bulk migration: a remake or unrelated work sharing the
         * exact title would migrate silently. It stays on the list for review, where its
         * "no data to validate" verdict mark is visible.
         */
        data class AutoAcceptWithoutEvidence(val candidate: SManga) : MatchResult

        /**
         * Needs manual review (e.g. 0 matches, multiple identical matches, or same URL
         * as current). Author/genre conflicts are never a review reason (fork.86).
         */
        data class NeedsReview(
            val reason: Reason,
            val candidates: List<SManga> = emptyList(),
        ) : MatchResult {
            enum class Reason {
                NO_MATCH,
                MULTIPLE_EXACT_MATCHES,
                SAME_URL,

                /** B-1 soft veto: every exact candidate carries evaluated contradictory evidence. */
                CONTRADICTORY_EVIDENCE,
            }
        }
    }

    // Señales secundarias (autor/géneros) opcionales y al final: las llamadas existentes de
    // 3 argumentos (título, url, candidatos) compilan sin cambios y, con autor/géneros nulos,
    // la compatibilidad es siempre cierta — comportamiento idéntico al previo.
    fun findMatch(
        currentTitle: String,
        currentUrl: String,
        candidates: List<SManga>,
        currentAuthor: String? = null,
        currentGenres: List<String>? = null,
    ): MatchResult = matchCore(
        currentTitle,
        currentUrl,
        candidates,
        currentAuthor,
        currentGenres,
        evidenceSupplied = false,
    )

    /**
     * The exact pass with metadata evidence explicitly supplied by the caller (M1): when
     * author AND genres are absent on BOTH sides, the single exact match comes back as
     * [MatchResult.AutoAcceptWithoutEvidence] instead of [MatchResult.AutoAccept] — the
     * candidate is offered but must not auto-preselect for bulk migration.
     */
    fun findMatchWithEvidence(
        currentTitle: String,
        currentUrl: String,
        candidates: List<SManga>,
        currentAuthor: String?,
        currentGenres: List<String>?,
    ): MatchResult = matchCore(
        currentTitle,
        currentUrl,
        candidates,
        currentAuthor,
        currentGenres,
        evidenceSupplied = true,
    )

    private fun matchCore(
        currentTitle: String,
        currentUrl: String,
        candidates: List<SManga>,
        currentAuthor: String?,
        currentGenres: List<String>?,
        evidenceSupplied: Boolean,
    ): MatchResult {
        if (candidates.isEmpty()) {
            return MatchResult.NeedsReview(MatchResult.NeedsReview.Reason.NO_MATCH)
        }

        val normalizedCurrent = normalize(currentTitle)
        if (normalizedCurrent.isEmpty()) {
            return MatchResult.NeedsReview(MatchResult.NeedsReview.Reason.NO_MATCH, candidates)
        }

        val currentAuthors = normalizeAuthors(currentAuthor)
        val currentGenreSet = normalizeGenres(currentGenres)

        fun candidateAuthorCompatible(candidate: SManga): Boolean =
            isAuthorCompatible(currentAuthors, normalizeAuthors(candidate.author))

        fun candidateGenreCompatible(candidate: SManga): Boolean =
            isGenreCompatible(currentGenreSet, normalizeGenres(candidate.getGenres()))

        val exactMatches = candidates.filter { candidate ->
            normalize(candidate.title) == normalizedCurrent
        }
        if (exactMatches.isEmpty()) {
            return MatchResult.NeedsReview(MatchResult.NeedsReview.Reason.NO_MATCH, candidates)
        }

        // B-1 soft veto (audit B, altos 3-4): evaluated contradictory
        // evidence blocks auto-identification — a matching author does not
        // override contradictory genres — and a no-data candidate never
        // outranks one with positive evidence. Pool selection is the pure
        // SoftVetoPolicy; empty pool means manual review, never the old
        // fall-back to all exact matches.
        val evidence = exactMatches.map { candidate ->
            val candidateAuthors = normalizeAuthors(candidate.author)
            val candidateGenres = normalizeGenres(candidate.getGenres())
            SoftVetoPolicy.Evidence(
                authorContradiction = currentAuthors.isNotEmpty() && candidateAuthors.isNotEmpty() &&
                    currentAuthors.intersect(candidateAuthors).isEmpty(),
                genreContradiction = currentGenreSet.isNotEmpty() && candidateGenres.isNotEmpty() &&
                    currentGenreSet.intersect(candidateGenres).isEmpty(),
                authorMatch = currentAuthors.isNotEmpty() && candidateAuthors.isNotEmpty() &&
                    currentAuthors.intersect(candidateAuthors).isNotEmpty(),
                genreMatch = currentGenreSet.isNotEmpty() && candidateGenres.isNotEmpty() &&
                    currentGenreSet.intersect(candidateGenres).isNotEmpty(),
            )
        }
        val poolIndices = SoftVetoPolicy.selectablePool(evidence)
        if (poolIndices.isEmpty()) {
            return MatchResult.NeedsReview(
                MatchResult.NeedsReview.Reason.CONTRADICTORY_EVIDENCE,
                exactMatches,
            )
        }
        val pool = poolIndices.map { exactMatches[it] }

        return when {
            pool.size == 1 -> {
                val candidate = pool.first()
                when {
                    candidate.url == currentUrl ->
                        MatchResult.NeedsReview(MatchResult.NeedsReview.Reason.SAME_URL, pool)
                    // M1: no comparable evidence on either side (no author on both, no genres
                    // on both) — offer the exact match but do not let it decide unattended.
                    evidenceSupplied &&
                        (
                            currentAuthors.isEmpty() && normalizeAuthors(candidate.author).isEmpty() &&
                                currentGenreSet.isEmpty() && normalizeGenres(candidate.getGenres()).isEmpty()
                            ) ->
                        MatchResult.AutoAcceptWithoutEvidence(candidate)
                    else -> MatchResult.AutoAccept(candidate)
                }
            }
            pool.size > 1 -> {
                MatchResult.NeedsReview(MatchResult.NeedsReview.Reason.MULTIPLE_EXACT_MATCHES, pool)
            }
            else -> {
                MatchResult.NeedsReview(MatchResult.NeedsReview.Reason.NO_MATCH, candidates)
            }
        }
    }
}

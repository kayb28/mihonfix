package fork.core.genres

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.util.Locale

/**
 * Behavior tests of the library genre catalog (fork.78, the commission of
 * 2026-12-13: which genres exist across the library's saved sheets and how
 * many distinct ones there are — never how often each one repeats).
 */
class GenreCatalogTest {

    @Test
    fun `case and accents fold into one genre`() {
        // The commission's exact example: «Acción» and «accion» count once.
        val genres = GenreCatalog.alphabeticalGenres(
            listOf(
                listOf("Acción", "Comedia"),
                listOf("accion"),
                listOf("ACCIÓN"),
            ),
        )
        // All three spellings tie at 1 occurrence: the first seen is shown.
        genres shouldBe listOf("Acción", "Comedia")
    }

    @Test
    fun `the shown spelling is the most common one`() {
        val genres = GenreCatalog.alphabeticalGenres(
            listOf(
                listOf("webtoon"),
                listOf("Webtoon", "Webtoon"),
                listOf("WEBTOON"),
            ),
        )
        genres shouldBe listOf("Webtoon")
    }

    @Test
    fun `the list comes back alphabetically by the folded key`() {
        val genres = GenreCatalog.alphabeticalGenres(
            listOf(
                listOf("Zombis", "Épsilon"),
                listOf("Aventura"),
                listOf("eta"),
            ),
        )
        // «Épsilon» folds to «epsilon», so it sorts with the e's — before
        // «eta» and after «Aventura» — instead of after the z's.
        genres shouldBe listOf("Aventura", "Épsilon", "eta", "Zombis")
    }

    @Test
    fun `titles without genres and blank entries contribute nothing`() {
        val genres = GenreCatalog.alphabeticalGenres(
            listOf(null, emptyList(), listOf("  ", "")),
        )
        genres shouldBe emptyList()
    }

    @Test
    fun `the total is the distinct genres across the whole library`() {
        val genres = GenreCatalog.alphabeticalGenres(
            listOf(
                // Repeats inside one title still count once.
                listOf("Acción", "Comedia", "Acción"),
                listOf("comedia", "Drama"),
                listOf("ACCIÓN"),
            ),
        )
        genres.size shouldBe 3
        genres shouldBe listOf("Acción", "Comedia", "Drama")
    }

    @Test
    fun `a library of the owner's size folds mixed spellings into its distinct genres`() {
        // ~2689 titles is the owner's library; sources spell the same genre
        // differently (case, accents). Two spellings per folded genre.
        val genresByTitle = (0 until 2689).map { i ->
            listOf(
                if (i % 2 == 0) "Acción" else "ACCIÓN",
                if (i % 3 == 0) "comedia" else "Comedia",
            )
        }
        // «Acción» (1345) beats «ACCIÓN» (1344); «Comedia» (1792) beats «comedia» (897).
        val genres = GenreCatalog.alphabeticalGenres(genresByTitle)
        genres shouldBe listOf("Acción", "Comedia")
    }

    @Test
    fun `folding does not depend on the device language`() {
        // The fold must never depend on the device language: a locale-dependent
        // lowercase (Java's toLowerCase()) turns «I» into the dotless «ı» under
        // Turkish and would split «Isekai», «isekai» and «ISEKAI» into three
        // keys. foldKey pins Locale.ROOT explicitly, and this test pins the
        // invariant under a Turkish default locale.
        val previous = Locale.getDefault()
        try {
            Locale.setDefault(Locale.forLanguageTag("tr"))
            GenreCatalog.alphabeticalGenres(
                listOf(listOf("Isekai"), listOf("isekai"), listOf("ISEKAI")),
            ) shouldBe listOf("Isekai")
        } finally {
            Locale.setDefault(previous)
        }
    }
}

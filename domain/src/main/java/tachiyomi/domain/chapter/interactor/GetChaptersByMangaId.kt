package tachiyomi.domain.chapter.interactor

import dev.zacsweers.metro.Inject
import tachiyomi.domain.chapter.model.Chapter
import tachiyomi.domain.chapter.repository.ChapterRepository

@Inject
class GetChaptersByMangaId(
    private val chapterRepository: ChapterRepository,
) {

    // AUD20-#2: failures (and cancellation) PROPAGATE. This used to catch every
    // Exception — CancellationException included — and return emptyList(), so a
    // failed read was indistinguishable from "the manga has no chapters": the
    // migration planned an empty read state and replaced the row anyway, losing
    // the user's read chapters in silence. Callers that can tolerate a failure
    // must say so at their own call site.
    suspend fun await(mangaId: Long, applyScanlatorFilter: Boolean = false): List<Chapter> {
        return chapterRepository.getChapterByMangaId(mangaId, applyScanlatorFilter)
    }
}

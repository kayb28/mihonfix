package tachiyomi.domain.chapter.interactor

import dev.zacsweers.metro.Inject
import tachiyomi.domain.chapter.model.ChapterUpdate
import tachiyomi.domain.chapter.repository.ChapterRepository

@Inject
class UpdateChapter(
    private val chapterRepository: ChapterRepository,
) {

    // AUD20-#2: failures (and cancellation) PROPAGATE. This used to catch every
    // Exception and only log it, so a failed chapter write returned as success:
    // the migration marked itself done while the read state was never persisted.
    // Callers that can tolerate a failure must say so at their own call site.
    suspend fun await(chapterUpdate: ChapterUpdate) {
        chapterRepository.update(chapterUpdate)
    }

    suspend fun awaitAll(chapterUpdates: List<ChapterUpdate>) {
        chapterRepository.updateAll(chapterUpdates)
    }
}

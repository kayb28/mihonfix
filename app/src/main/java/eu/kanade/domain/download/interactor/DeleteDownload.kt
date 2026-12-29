package eu.kanade.domain.download.interactor

import dev.zacsweers.metro.Inject
import eu.kanade.tachiyomi.data.download.DownloadManager
import tachiyomi.domain.chapter.model.Chapter
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.source.service.SourceManager

@Inject
class DeleteDownload(
    private val sourceManager: SourceManager,
    private val downloadManager: DownloadManager,
) {

    /**
     * @return true when every chapter was deleted or already absent. An uninstalled
     * source still resolves through its stub, whose name is the download folder's,
     * so its files are not orphaned behind a silent success.
     */
    suspend fun awaitAll(manga: Manga, vararg chapters: Chapter): Boolean {
        val source = sourceManager.getOrStub(manga.source)
        val deleted = downloadManager.deleteChapters(chapters.toList(), manga, source)
        return deleted.size == chapters.size
    }
}

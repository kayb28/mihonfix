package eu.kanade.tachiyomi.ui.reader.loader

import android.content.Context
import com.hippo.unifile.UniFile
import eu.kanade.tachiyomi.data.download.DownloadManager
import eu.kanade.tachiyomi.data.download.DownloadProvider
import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.ui.reader.model.ReaderChapter
import eu.kanade.tachiyomi.ui.reader.model.ReaderPage
import mihon.core.archive.archiveReader
import tachiyomi.domain.manga.model.Manga
import uy.kohesive.injekt.injectLazy
import java.io.IOException

/**
 * Loader used to load a chapter from the downloaded chapters.
 */
internal class DownloadPageLoader(
    private val chapter: ReaderChapter,
    private val manga: Manga,
    private val source: Source,
    private val downloadManager: DownloadManager,
    private val downloadProvider: DownloadProvider,
) : PageLoader() {

    private val context: Context by injectLazy()

    private var archivePageLoader: ArchivePageLoader? = null

    override var isLocal: Boolean = true

    override suspend fun getPages(): List<ReaderPage> {
        val dbChapter = chapter.chapter
        val chapterPath = downloadProvider.findChapterDir(
            dbChapter.name,
            dbChapter.scanlator,
            dbChapter.url,
            manga.title,
            source,
        )
        return if (chapterPath?.isFile == true) {
            getPagesFromArchive(chapterPath)
        } else {
            getPagesFromDirectory()
        }
    }

    override fun recycle() {
        super.recycle()
        archivePageLoader?.recycle()
    }

    private suspend fun getPagesFromArchive(file: UniFile): List<ReaderPage> {
        val loader = ArchivePageLoader(file.archiveReader(context)).also { archivePageLoader = it }
        return loader.getPages()
    }

    private suspend fun getPagesFromDirectory(): List<ReaderPage> {
        val pages = downloadManager.buildPageList(source, manga, chapter.chapter)
        return pages.map { page ->
            ReaderPage(page.index, page.url, page.imageUrl) {
                val uri = page.uri ?: throw IOException("Downloaded page ${page.index + 1} has no file")
                context.contentResolver.openInputStream(uri)
                    ?: throw IOException("Downloaded page ${page.index + 1} could not be opened")
            }.apply {
                // Ready only once the file actually opens; a vanished page is an error, not a crash
                status = try {
                    stream?.invoke()?.close()
                    Page.State.Ready
                } catch (e: Exception) {
                    Page.State.Error(e)
                }
            }
        }
    }

    override suspend fun loadPage(page: ReaderPage) {
        if (isRecycled) return
        archivePageLoader?.loadPage(page)
    }

    override fun retryPage(page: ReaderPage) {
        if (isRecycled) return
        page.status = try {
            val stream = page.stream ?: throw IOException("Downloaded page ${page.index + 1} has no file")
            stream().close()
            Page.State.Ready
        } catch (e: Exception) {
            Page.State.Error(e)
        }
    }
}

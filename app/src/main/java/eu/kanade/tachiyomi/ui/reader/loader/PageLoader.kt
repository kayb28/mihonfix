package eu.kanade.tachiyomi.ui.reader.loader

import androidx.annotation.CallSuper
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.ui.reader.model.ReaderPage
import java.io.IOException

/**
 * A loader used to load pages into the reader. Any open resources must be cleaned up when the
 * method [recycle] is called.
 */
abstract class PageLoader {

    /**
     * Whether this loader has been already recycled.
     */
    var isRecycled = false
        private set

    abstract var isLocal: Boolean

    /**
     * Returns the list of pages of a chapter.
     */
    abstract suspend fun getPages(): List<ReaderPage>

    /**
     * Loads the page. May also preload other pages.
     * Progress of the page loading should be followed via [page.statusFlow].
     * [loadPage] is not currently guaranteed to complete, so it should be launched asynchronously.
     */
    open suspend fun loadPage(page: ReaderPage) {}

    /**
     * Retries the given [page] in case it failed to load.
     *
     * The default implementation serves the local loaders (V19.4): their pages carry a
     * stream that reopens the underlying file or archive entry, so retrying is reopening
     * it — the page goes back to [Page.State.Ready] only if the stream actually opens,
     * otherwise it lands in [Page.State.Error] with the cause instead of staying failed
     * with no way forward. Loaders that fetch (online, downloaded) override this.
     */
    open fun retryPage(page: ReaderPage) {
        if (isRecycled) return
        page.status = try {
            val stream = page.stream ?: throw IOException("Page ${page.index + 1} has no stream to reopen")
            stream().close()
            Page.State.Ready
        } catch (e: Exception) {
            Page.State.Error(e)
        }
    }

    /**
     * Fallo D: the image failed to decode, so the loader discards the cached file (when it has
     * one) and fetches the page again. Called by the viewers at most
     * [eu.kanade.tachiyomi.ui.reader.viewer.TruncatedImageRecoveryPolicy.MAX_RECOVERY_ATTEMPTS]
     * times per page.
     */

    // D-5: only loaders that really re-download may suppress the error.
    open val supportsTruncatedRecovery: Boolean = false

    open fun retryAfterTruncatedImage(page: ReaderPage) {
        retryPage(page)
    }

    /**
     * Recycles this loader. Implementations must override this method to clean up any active
     * resources.
     */
    @CallSuper
    open fun recycle() {
        isRecycled = true
    }
}

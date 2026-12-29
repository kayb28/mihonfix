package eu.kanade.tachiyomi.ui.reader.loader

import eu.kanade.tachiyomi.network.GET
import eu.kanade.tachiyomi.network.awaitSuccess
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.online.HttpSource
import eu.kanade.tachiyomi.ui.reader.model.ReaderChapter
import eu.kanade.tachiyomi.ui.reader.model.TextReaderPage
import fork.core.sources.TextChapterExtractionPolicy
import kotlinx.coroutines.CancellationException

/**
 * One-shot rescue for a chapter whose page list came back empty: some sources hide
 * text-only novel chapters behind that empty list, so the chapter page's HTML is
 * fetched once and the pure fork-core policy decides whether it holds prose.
 *
 * This class only transports: it downloads the HTML with the source's own session
 * and builds the pages from the policy's verdict. Whether the HTML is prose is the
 * policy's decision ([TextChapterExtractionPolicy]), never this class's.
 *
 * Any failure — the fetch, a non-success response, the policy — returns null, and
 * the caller ([ChapterLoader]) raises exactly the usual empty-page-list error: a
 * failed rescue leaves no partial state and marks nothing as read.
 *
 * The HTML fetch follows the pattern the text-chapter probe (PR #219) settled:
 * `pageListRequest` is protected in [HttpSource], so its default form is rebuilt
 * from the public pieces — `GET(baseUrl + chapter.url, headers)` on the source's
 * own client. Known limitation, the same one the probe recorded: sources that
 * override `pageListRequest` with a POST or their own headers are not reproduced
 * by this HTML step, so their text chapters are not rescued.
 *
 * Cache exclusion: the rescue runs in [ChapterLoader], outside [HttpPageLoader]'s
 * page fetch, and the pages it builds carry no image url. The one place that could
 * still leak them into the cache is [HttpPageLoader.recycle], which persists the
 * loaded page list on close; it skips any list holding a [TextReaderPage].
 *
 * Truncation (ronda-2 Q2, declared): the HTML read is bounded at
 * [MAX_HTML_BYTES]; a longer chapter page is judged by the policy on its first
 * bytes only. Prose that starts past the cut is not rescued, and a container
 * opened before the cut is extracted incomplete — the bound stays because the
 * alternative is an unbounded body in memory, but the verdict's basis is a
 * partial document and this note is where that is written down.
 */
internal object TextChapterRescue {

    /**
     * The chapter's text pages (indices 0..n-1, url = the chapter's url), or null
     * when the chapter page holds no prose or the rescue could not run.
     */
    suspend fun tryRescue(source: HttpSource, chapter: ReaderChapter): List<TextReaderPage>? {
        val html = try {
            val request = GET(joinUrl(source.baseUrl, chapter.chapter.url), source.headers)
            source.client.newCall(request).awaitSuccess().use { response ->
                // D-13: bounded HTML read, never the whole body unbounded.
                response.peekBody(MAX_HTML_BYTES).string()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            return null
        }

        val extraction = try {
            TextChapterExtractionPolicy.extract(html)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            return null
        }

        // D-21: prose verdict with zero pages is not a loaded chapter.
        if (!extraction.hasProse || extraction.pages.isEmpty()) {
            return null
        }
        return extraction.pages.mapIndexed { index, text ->
            // D-14: text pages are Ready as they stand for every consumer.
            TextReaderPage(index, chapter.chapter.url, text).also {
                it.status = Page.State.Ready
            }
        }
    }

    private const val MAX_HTML_BYTES = 2_000_000L

    /** D-13: absolute chapter URLs stand; relative ones join with one slash. */
    internal fun joinUrl(baseUrl: String, url: String): String = when {
        url.startsWith("http://") || url.startsWith("https://") -> url
        // Ronda-2 Q6: a protocol-relative URL inherits the SOURCE's scheme,
        // not a forced https — an http-only source's rescue used to fail here.
        url.startsWith("//") -> baseUrl.substringBefore("://", "https") + ":" + url
        else -> baseUrl.trimEnd('/') + "/" + url.trimStart('/')
    }
}

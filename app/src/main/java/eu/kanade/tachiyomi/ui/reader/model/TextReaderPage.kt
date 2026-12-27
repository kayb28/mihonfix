package eu.kanade.tachiyomi.ui.reader.model

/**
 * A reader page that carries novel prose instead of an image.
 *
 * It is born and lives only in the app module: the `Page` of source-api is a frozen
 * contract with the Keiyoushi extensions, so a text page is a [ReaderPage] subclass
 * built by the text-chapter rescue (see `TextChapterRescue` in the loader package)
 * when a source's page list comes back empty but the chapter page holds prose.
 * Its [url] is the chapter's own url and it has no image url: nothing about it may
 * ever be treated as an image (in particular, it is never written to the chapter
 * cache — see `HttpPageLoader.recycle`).
 */
class TextReaderPage(
    index: Int,
    url: String,
    val text: String,
) : ReaderPage(index, url)

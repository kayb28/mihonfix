package mihon.data.cache

/**
 * Pure decisions for the chapter image cache: what an entry is keyed by and
 * whether a response may be stored as an image.
 */
object ChapterImageCachePolicy {

    /**
     * The same URL can serve different bytes per source, manga or chapter
     * (cookies, referer, signed placeholders), so the URL alone is not a key.
     * Lengths keep the parts unambiguous whatever the URL contains.
     */
    fun key(sourceId: Long, mangaId: Long, chapterId: Long, imageUrl: String): String =
        "img:$sourceId:$mangaId:$chapterId:${imageUrl.length}:$imageUrl"

    /**
     * A response is stored only when it succeeded, carried bytes, and is an
     * image: either its content type says so or the bytes decode as one.
     * An error page or an empty body must not poison the cache for a day.
     */
    fun accepts(httpCode: Int, contentType: String?, bytesWritten: Long, detectedAsImage: Boolean): Boolean {
        if (httpCode !in 200..299) return false
        if (bytesWritten <= 0) return false
        if (detectedAsImage) return true
        val mime = contentType?.substringBefore(';')?.trim()?.lowercase()
        return mime != null && mime.startsWith("image/")
    }
}

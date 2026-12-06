package eu.kanade.tachiyomi.ui.reader.loader

/**
 * P7 «HQ: primera página en espera cuando portada = página 1» (ORDEN CONSOLIDADA
 * ÚNICA, Prioridad 7): the pure decision for the chapter's INITIAL load plan in
 * [HttpPageLoader.getPages]. This evidence branch holds the CURRENT conduct — the
 * chapter starts as chunks of ONE page in series, so the whole plan parks on
 * `joinAll` while page 0 (a manhua cover that IS the first page) downloads alone.
 * The fix lands the same rolling plan the viewer replans with on every page turn
 * (start 3, end 5) so the prefetch never blocks on the first page — the order's
 * §2 «que el prefetch no se bloquee en ella», without touching quality or the
 * cover cache.
 */
object ChapterInitialLoadPolicy {

    /** The SAME rolling sizes the viewer replans with on every page turn (loadPage). */
    const val INITIAL_CHUNK_START_SIZE = 3

    const val INITIAL_CHUNK_END_SIZE = 5

    fun initialChunkStartSize(): Int = INITIAL_CHUNK_START_SIZE

    fun initialChunkEndSize(): Int = INITIAL_CHUNK_END_SIZE
}

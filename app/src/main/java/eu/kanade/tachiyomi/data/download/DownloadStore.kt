package eu.kanade.tachiyomi.data.download

import android.content.Context
import androidx.core.content.edit
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import eu.kanade.tachiyomi.data.download.model.Download
import eu.kanade.tachiyomi.source.online.HttpSource
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import tachiyomi.domain.chapter.interactor.GetChapter
import tachiyomi.domain.manga.interactor.GetManga
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.source.service.SourceManager
import java.util.concurrent.atomic.AtomicInteger

/**
 * This class is used to persist active downloads across application restarts.
 */
@Inject
@SingleIn(AppScope::class)
class DownloadStore(
    context: Context,
    private val sourceManager: SourceManager,
    private val json: Json,
    private val getManga: GetManga,
    private val getChapter: GetChapter,
) {

    /**
     * Preference file where active downloads are stored.
     */
    private val preferences by lazy { context.getSharedPreferences("active_downloads", Context.MODE_PRIVATE) }

    /**
     * Counter used to keep the queue order.
     */
    private val counter = AtomicInteger(0)

    @Volatile
    private var counterReady = false

    // Serializes counter seeding with writes so restored orders never collide with new ones
    private val writeLock = Any()

    /**
     * Adds a list of downloads to the store.
     *
     * @param downloads the list of downloads to add.
     */
    fun addAll(downloads: List<Download>) {
        if (downloads.isEmpty()) return
        synchronized(writeLock) {
            seedCounter()
            // commit: apply() can lose the queue if the process dies right after enqueueing
            preferences.edit(commit = true) {
                downloads.forEach { putString(getKey(it), serialize(it)) }
            }
        }
    }

    private fun seedCounter() {
        if (counterReady) return
        val maxOrder = preferences.all.values
            .mapNotNull { (it as? String)?.let(::deserialize)?.order }
            .maxOrNull() ?: -1
        counter.set(maxOf(counter.get(), maxOrder + 1))
        counterReady = true
    }

    /**
     * Removes a download from the store.
     *
     * @param download the download to remove.
     */
    fun remove(download: Download) {
        preferences.edit(commit = true) {
            remove(getKey(download))
        }
    }

    /**
     * Removes a list of downloads from the store.
     *
     * @param downloads the download to remove.
     */
    fun removeAll(downloads: List<Download>) {
        if (downloads.isEmpty()) return
        preferences.edit(commit = true) {
            downloads.forEach { remove(getKey(it)) }
        }
    }

    /**
     * Removes all the downloads from the store.
     */
    fun clear() {
        preferences.edit(commit = true) {
            clear()
        }
    }

    /**
     * Returns the preference's key for the given download.
     *
     * @param download the download.
     */
    private fun getKey(download: Download): String {
        return download.chapter.id.toString()
    }

    /**
     * Returns the list of downloads to restore. It should be called in a background thread.
     */
    suspend fun restore(): List<Download> {
        val entries = preferences.all.entries
            .map { (key, value) -> key to (value as? String)?.let(::deserialize) }
        // Corrupt entries can never resolve; drop only those
        val corruptKeys = entries.filter { it.second == null }.map { it.first }
        if (corruptKeys.isNotEmpty()) {
            preferences.edit(commit = true) { corruptKeys.forEach { remove(it) } }
        }
        val objs = entries.mapNotNull { it.second }
            .sortedWith(compareBy({ it.order }, { it.chapterId }))

        val downloads = mutableListOf<Download>()
        val resolvedKeys = mutableListOf<String>()
        if (objs.isNotEmpty()) {
            val cachedManga = mutableMapOf<Long, Manga?>()
            // A chapter stored twice, or under a manga it doesn't belong to, is not restored twice
            for ((mangaId, chapterId) in objs.distinctBy { it.chapterId }) {
                val manga = cachedManga.getOrPut(mangaId) {
                    getManga.await(mangaId)
                } ?: continue
                val source = sourceManager.get(manga.source) as? HttpSource ?: continue
                val chapter = getChapter.await(chapterId) ?: continue
                if (chapter.mangaId != manga.id) continue
                downloads.add(Download(source, manga, chapter))
                resolvedKeys += chapterId.toString()
            }
        }

        // Only resolved entries leave the store (they are re-added with the queue);
        // an uninstalled source or a manga not yet restored must not lose its place
        if (resolvedKeys.isNotEmpty()) {
            preferences.edit(commit = true) { resolvedKeys.forEach { remove(it) } }
        }
        synchronized(writeLock) { seedCounter() }
        return downloads
    }

    /**
     * Converts a download to a string.
     *
     * @param download the download to serialize.
     */
    private fun serialize(download: Download): String {
        val obj = DownloadObject(download.manga.id, download.chapter.id, counter.getAndIncrement())
        return json.encodeToString(obj)
    }

    /**
     * Restore a download from a string.
     *
     * @param string the download as string.
     */
    private fun deserialize(string: String): DownloadObject? {
        return try {
            json.decodeFromString<DownloadObject>(string)
        } catch (e: Exception) {
            null
        }
    }
}

/**
 * Class used for download serialization
 *
 * @param mangaId the id of the manga.
 * @param chapterId the id of the chapter.
 * @param order the order of the download in the queue.
 */
@Serializable
private data class DownloadObject(val mangaId: Long, val chapterId: Long, val order: Int)

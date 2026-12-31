package eu.kanade.tachiyomi.data.download

import android.content.Context
import androidx.core.content.edit
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import logcat.LogPriority
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.chapter.model.Chapter
import tachiyomi.domain.manga.model.Manga

/**
 * Class used to keep a list of chapters for future deletion.
 *
 * @param context the application context.
 */
@Inject
@SingleIn(AppScope::class)
class DownloadPendingDeleter(
    context: Context,
    private val json: Json,
) {

    /**
     * Preferences used to store the list of chapters to delete.
     */
    private val preferences by lazy { context.getSharedPreferences("chapters_to_delete", Context.MODE_PRIVATE) }

    /**
     * The last entry whose state could not be persisted (a failed commit), kept
     * so a later addition for the same manga rewrites the whole entry instead of
     * basing itself on the stale stored one. Null whenever preferences are
     * authoritative; nothing is retained after a successful commit.
     */
    private var lastAddedEntry: Entry? = null

    /**
     * Adds a list of chapters for future deletion.
     *
     * @param chapters the chapters to be deleted.
     * @param manga the manga of the chapters.
     */
    @Synchronized
    fun addChapters(chapters: List<Chapter>, manga: Manga) {
        // An empty add must not persist an entry with nothing to delete
        if (chapters.isEmpty()) return

        val lastEntry = lastAddedEntry
        val newEntry = if (lastEntry != null && lastEntry.manga.id == manga.id) {
            // Unpersisted state for this manga: base the addition on it, and
            // always write, so the failed commit is retried even if this add
            // itself changes nothing
            val newChapters = lastEntry.chapters.addUniqueById(chapters)
            lastEntry.copy(chapters = newChapters, manga = manga.toEntry())
        } else {
            val existingEntry = preferences.getString(manga.id.toString(), null)
            val savedEntry = existingEntry?.let {
                try {
                    json.decodeFromString<Entry>(it)
                } catch (e: Exception) {
                    // A corrupt entry must not poison every later addition
                    logcat(LogPriority.ERROR, e) { "Discarding corrupt pending deletion entry" }
                    null
                }
            }
            if (savedEntry != null) {
                // Append new chapters, refreshing stored chapter metadata
                val newChapters = savedEntry.chapters.addUniqueById(chapters)

                // If nothing was added and no stored metadata changed, do nothing.
                // The manga's current title and source count as metadata: they are
                // refreshed, not the ones from when it was first queued
                if (newChapters == savedEntry.chapters && savedEntry.manga == manga.toEntry()) return

                savedEntry.copy(chapters = newChapters, manga = manga.toEntry())
            } else {
                // No entry has been found yet, create a new one
                Entry(chapters.distinctBy { it.id }.map { it.toEntry() }, manga.toEntry())
            }
        }

        // Save current state synchronously: an async apply lost to process
        // death would orphan the chapters queued for deletion
        val committed = preferences.edit()
            .putString(newEntry.manga.id.toString(), json.encodeToString(newEntry))
            .commit()
        if (committed) {
            if (lastAddedEntry?.manga?.id == manga.id) lastAddedEntry = null
        } else {
            logcat(LogPriority.ERROR) { "Failed to persist pending chapter deletions" }
            // Kept so a later addition rewrites the whole entry
            lastAddedEntry = newEntry
        }
    }

    /**
     * Returns the list of chapters to be deleted grouped by its manga.
     *
     * Note: the returned list of manga and chapters only contain basic information needed by the
     * downloader, so don't use them for anything else.
     */
    @Synchronized
    fun getPendingChapters(): Map<Manga, List<Chapter>> {
        // Peek only: entries are removed by confirmDeleted once the caller
        // actually deleted them, so dying in between retries next time.
        // Merge, never overwrite, if two stored entries name the same manga.
        return decodeAll()
            .groupBy { it.manga.id }
            .values
            .associate { group ->
                group.first().manga.toModel() to group
                    .flatMap { it.chapters }
                    .distinctBy { it.id }
                    .map { it.toModel() }
            }
    }

    /**
     * Removes [chapterIds] of [manga] from the pending queue after they were
     * deleted. Chapters queued meanwhile for the same manga are kept.
     */
    @Synchronized
    fun confirmDeleted(manga: Manga, chapterIds: Collection<Long>) {
        val key = manga.id.toString()
        val current = preferences.getString(key, null)?.let {
            try {
                json.decodeFromString<Entry>(it)
            } catch (e: Exception) {
                logcat(LogPriority.ERROR, e) { "Discarding corrupt pending deletion entry" }
                null
            }
        }
        val remaining = current?.chapters.orEmpty().filterNot { it.id in chapterIds }
        val editor = preferences.edit()
        if (current == null || remaining.isEmpty()) {
            editor.remove(key)
        } else {
            editor.putString(key, json.encodeToString(current.copy(chapters = remaining)))
        }
        val committed = editor.commit()
        if (!committed) {
            // The consumed queue could resurrect against a redownloaded
            // chapter after process death; nothing more can be done here
            logcat(LogPriority.ERROR) { "Failed to persist pending deletion cleanup" }
        }
        if (committed) {
            if (lastAddedEntry?.manga?.id == manga.id) lastAddedEntry = null
        } else {
            // Preferences still hold the consumed chapters; base the next
            // addition for this manga on what actually remains, so they are
            // not resurrected against a redownloaded chapter in this process
            lastAddedEntry = Entry(remaining, current?.manga ?: manga.toEntry())
        }
    }

    /**
     * Decodes all the chapters from preferences.
     */
    private fun decodeAll(): List<Entry> {
        return preferences.all.values.mapNotNull { rawEntry ->
            try {
                (rawEntry as? String)?.let { json.decodeFromString<Entry>(it) }
                    ?.takeIf { it.chapters.isNotEmpty() }
            } catch (e: Exception) {
                logcat(LogPriority.ERROR, e) { "Discarding corrupt pending-deletion entry" }
                null
            }
        }
    }

    /**
     * Returns a copy of chapter entries ensuring no duplicates by chapter id.
     */
    private fun List<ChapterEntry>.addUniqueById(chapters: List<Chapter>): List<ChapterEntry> {
        val byId = chapters.associateBy { it.id }
        // Refresh stored chapter metadata (name/scanlator/url may have changed)
        val newList = map { entry -> byId[entry.id]?.toEntry() ?: entry }.toMutableList()
        for (chapter in chapters) {
            // Against the growing list, so repeats inside [chapters] are dropped too
            if (newList.none { it.id == chapter.id }) {
                newList.add(chapter.toEntry())
            }
        }
        return newList
    }

    /**
     * Returns a manga entry from a manga model.
     */
    private fun Manga.toEntry() = MangaEntry(id, url, title, source)

    /**
     * Returns a chapter entry from a chapter model.
     */
    private fun Chapter.toEntry() = ChapterEntry(id, url, name, scanlator)

    /**
     * Returns a manga model from a manga entry.
     */
    private fun MangaEntry.toModel() = Manga.create().copy(
        url = url,
        title = title,
        source = source,
        id = id,
    )

    /**
     * Returns a chapter model from a chapter entry.
     */
    private fun ChapterEntry.toModel() = Chapter.create().copy(
        id = id,
        url = url,
        name = name,
        scanlator = scanlator,
    )

    /**
     * Class used to save an entry of chapters with their manga into preferences.
     */
    @Serializable
    private data class Entry(
        val chapters: List<ChapterEntry>,
        val manga: MangaEntry,
    )

    /**
     * Class used to save an entry for a chapter into preferences.
     */
    @Serializable
    private data class ChapterEntry(
        val id: Long,
        val url: String,
        val name: String,
        val scanlator: String? = null,
    )

    /**
     * Class used to save an entry for a manga into preferences.
     */
    @Serializable
    private data class MangaEntry(
        val id: Long,
        val url: String,
        val title: String,
        val source: Long,
    )
}

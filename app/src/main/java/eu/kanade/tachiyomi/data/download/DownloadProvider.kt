package eu.kanade.tachiyomi.data.download

import android.content.ContentResolver
import android.content.Context
import com.hippo.unifile.UniFile
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.util.lang.Hash.md5
import eu.kanade.tachiyomi.util.storage.DiskUtil
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import logcat.LogPriority
import tachiyomi.core.common.i18n.stringResource
import tachiyomi.core.common.storage.displayablePath
import tachiyomi.core.common.util.system.ImageUtil
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.chapter.model.Chapter
import tachiyomi.domain.library.service.LibraryPreferences
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.storage.service.StorageManager
import tachiyomi.i18n.MR
import java.io.IOException

/**
 * This class is used to provide the directories where the downloads should be saved.
 * It uses the following path scheme: /<root downloads dir>/<source name>/<manga>/<chapter>
 *
 * @param context the application context.
 */
@Inject
@SingleIn(AppScope::class)
class DownloadProvider(
    private val context: Context,
    private val storageManager: StorageManager,
    private val libraryPreferences: LibraryPreferences,
) {

    private val downloadsDir: UniFile?
        get() = storageManager.getDownloadsDirectory()

    /**
     * Returns the download directory for a manga. For internal use only.
     *
     * @param mangaTitle the title of the manga to query.
     * @param source the source of the manga.
     */
    internal suspend fun getMangaDir(mangaTitle: String, source: Source): Result<UniFile> =
        withContext(Dispatchers.IO) { createMangaDir(mangaTitle, source) }

    private fun createMangaDir(mangaTitle: String, source: Source): Result<UniFile> {
        val downloadsDir = downloadsDir
        if (downloadsDir == null) {
            logcat(LogPriority.ERROR) { "Failed to create download directory" }
            return Result.failure(
                IOException(context.stringResource(MR.strings.storage_failed_to_create_download_directory)),
            )
        }

        // Reuse a folder from an older naming scheme or the other
        // non-ASCII setting instead of growing a parallel tree next to it
        val sourceDirName = getSourceDirName(source)
        val sourceDir = getSourceDirNames(source).firstNotNullOfOrNull { name ->
            downloadsDir.findFile(name)?.takeIf { it.isDirectory }
        } ?: downloadsDir.createDirectory(sourceDirName)
        if (sourceDir == null || !sourceDir.isDirectory) {
            val displayablePath = downloadsDir.displayablePath + "/$sourceDirName"
            logcat(LogPriority.ERROR) { "Failed to create source download directory: $displayablePath" }
            return Result.failure(
                IOException(context.stringResource(MR.strings.storage_failed_to_create_directory, displayablePath)),
            )
        }

        val mangaDirName = getMangaDirName(mangaTitle, source.id)
        // createDirectory returns an existing entry too: a file with this name is
        // not a usable directory and must fail here, not far downstream
        val mangaDir = getMangaDirNames(mangaTitle, source.id).firstNotNullOfOrNull { name ->
            sourceDir.findFile(name)?.takeIf { it.isDirectory }
        } ?: sourceDir.createDirectory(mangaDirName)
        if (mangaDir == null || !mangaDir.isDirectory) {
            val displayablePath = sourceDir.displayablePath + "/$mangaDirName"
            logcat(LogPriority.ERROR) { "Failed to create manga download directory: $displayablePath" }
            return Result.failure(
                IOException(context.stringResource(MR.strings.storage_failed_to_create_directory, displayablePath)),
            )
        }

        return Result.success(mangaDir)
    }

    /**
     * Returns the download directory for a source if it exists.
     *
     * @param source the source to query.
     */
    suspend fun findSourceDir(source: Source): UniFile? = withContext(Dispatchers.IO) {
        getSourceDirNames(source).firstNotNullOfOrNull { name ->
            downloadsDir?.findFile(name)?.takeIf { it.isDirectory }
        }
    }

    /**
     * Returns the download directory for a manga if it exists.
     *
     * @param mangaTitle the title of the manga to query.
     * @param source the source of the manga.
     */
    suspend fun findMangaDir(mangaTitle: String, source: Source): UniFile? = withContext(Dispatchers.IO) {
        val sourceDir = findSourceDir(source) ?: return@withContext null
        getMangaDirNames(mangaTitle, source.id).firstNotNullOfOrNull { name ->
            sourceDir.findFile(name)?.takeIf { it.isDirectory }
        }
    }

    /**
     * Returns the download directory for a chapter if it exists.
     *
     * @param chapterName the name of the chapter to query.
     * @param chapterScanlator scanlator of the chapter to query
     * @param mangaTitle the title of the manga to query.
     * @param source the source of the chapter.
     */
    suspend fun findChapterDir(
        chapterName: String,
        chapterScanlator: String?,
        chapterUrl: String,
        mangaTitle: String,
        source: Source,
    ): UniFile? = withContext(Dispatchers.IO) {
        val mangaDir = findMangaDir(mangaTitle, source) ?: return@withContext null
        getValidChapterDirNames(chapterName, chapterScanlator, chapterUrl).asSequence()
            .mapNotNull { name -> mangaDir.findFile(name)?.takeIf { it.isChapterEntry(name) } }
            .firstOrNull()
    }

    /**
     * Returns a list of downloaded directories for the chapters that exist.
     *
     * @param chapters the chapters to query.
     * @param manga the manga of the chapter.
     * @param source the source of the chapter.
     */
    suspend fun findChapterDirs(
        chapters: List<Chapter>,
        manga: Manga,
        source: Source,
    ): Pair<UniFile?, Map<Long, UniFile>> = withContext(Dispatchers.IO) {
        val mangaDir = findMangaDir(manga.title, source) ?: return@withContext null to emptyMap()
        mangaDir to findChapterDirs(chapters, mangaDir)
    }

    /**
     * Returns the ids of the chapters whose download directory exists.
     *
     * @param chapters the chapters to query.
     * @param manga the manga of the chapters.
     * @param source the source of the chapters.
     */
    suspend fun findDownloadedChapterIds(
        chapters: List<Chapter>,
        manga: Manga,
        source: Source,
    ): Set<Long> = withContext(Dispatchers.IO) {
        val mangaDir = findMangaDir(manga.title, source) ?: return@withContext emptySet()
        // Existence is not a valid download: an empty folder or CBZ must
        // stay queueable so it can be repaired by downloading again
        findChapterDirs(chapters, mangaDir)
            .filterValues { isUsableDownload(it) }
            .keys
    }

    private fun isUsableDownload(file: UniFile): Boolean {
        return when {
            file.isFile -> file.length() > 0
            file.isDirectory -> file.listFiles().orEmpty().any {
                it.isFile && it.length() > 0 && ImageUtil.isImage(it.name)
            }
            else -> false
        }
    }

    /**
     * Returns the download directory of each chapter that has one, keyed by chapter id.
     *
     * A chapter is looked for under every name it may have been downloaded with, with the chapters looked up in
     * parallel. On a storage access framework directory each lookup is a content resolver query, so from
     * [LIST_CHAPTER_DIRS_MIN_CHAPTERS] chapters on the directory is listed once instead and the names are matched
     * against the listing, ignoring case as the lookups do. Plain file directories are always looked up by name, as
     * their listing can leave out files another app created.
     *
     * @param chapters the chapters to query.
     * @param mangaDir the download directory of the chapters' manga.
     */
    private suspend fun findChapterDirs(chapters: List<Chapter>, mangaDir: UniFile): Map<Long, UniFile> {
        val isDocumentTree = mangaDir.uri.scheme == ContentResolver.SCHEME_CONTENT
        if (isDocumentTree && chapters.size >= LIST_CHAPTER_DIRS_MIN_CHAPTERS) {
            val listing = mangaDir.listFiles()
            if (listing != null) {
                // Keep every entry per name: a stray file must not hide the valid
                // .cbz or folder that shares its name in another capitalization
                val chapterDirs = listing
                    .filter { it.name != null }
                    .groupBy { it.name!!.lowercase() }
                return chapters
                    .mapNotNull { chapter ->
                        chapter.findDir { name ->
                            chapterDirs[name.lowercase()]?.firstOrNull { it.isChapterEntry(name) }
                        }?.let { chapter.id to it }
                    }
                    .toMap()
            }
            // A failed listing is not "no downloads": fall through to per-name lookups
        }
        return coroutineScope {
            chapters
                .map { chapter ->
                    async(chapterDirLookupDispatcher) {
                        // One failing lookup must not cancel the whole batch
                        try {
                            chapter.findDir { name ->
                                mangaDir.findFile(name)?.takeIf { it.isChapterEntry(name) }
                            }?.let { chapter.id to it }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            logcat(LogPriority.ERROR, e) { "Failed to look up downloaded chapter" }
                            null
                        }
                    }
                }
                .awaitAll()
                .filterNotNull()
                .toMap()
        }
    }

    /** A chapter entry is a folder, or a .cbz file for the archived name. */
    private fun UniFile.isChapterEntry(name: String): Boolean =
        if (name.endsWith(".cbz", ignoreCase = true)) isFile else isDirectory

    private fun Chapter.findDir(find: (String) -> UniFile?): UniFile? {
        return getValidChapterDirNames(name, scanlator, url).firstNotNullOfOrNull(find)
    }

    /**
     * Returns the download directory name for a source. The hash suffix keeps
     * sources whose names sanitise to the same folder apart.
     *
     * @param source the source to query.
     */
    fun getSourceDirName(
        source: Source,
        disallowNonAscii: Boolean = libraryPreferences.disallowNonAsciiFilenames.get(),
    ): String {
        return hashedDirName(source.toString(), "source:${source.id}", disallowNonAscii)
    }

    /**
     * Every name a source folder may have: current, legacy without hash, and
     * both under the other non-ASCII setting.
     */
    fun getSourceDirNames(source: Source): List<String> {
        val disallowNonAscii = libraryPreferences.disallowNonAsciiFilenames.get()
        return listOf(
            getSourceDirName(source, disallowNonAscii),
            legacyDirName(source.toString(), disallowNonAscii),
            getSourceDirName(source, !disallowNonAscii),
            legacyDirName(source.toString(), !disallowNonAscii),
        ).distinct()
    }

    /**
     * Returns the download directory name for a manga. The hash suffix keeps
     * titles that sanitise to the same folder (e.g. "A/B" and "A:B") apart.
     *
     * @param mangaTitle the title of the manga to query.
     * @param sourceId the id of the manga's source.
     */
    fun getMangaDirName(
        mangaTitle: String,
        sourceId: Long,
        disallowNonAscii: Boolean = libraryPreferences.disallowNonAsciiFilenames.get(),
    ): String {
        return hashedDirName(mangaTitle, "manga:$sourceId:$mangaTitle", disallowNonAscii)
    }

    /** Every name a manga folder may have, as [getSourceDirNames]. */
    fun getMangaDirNames(mangaTitle: String, sourceId: Long): List<String> {
        val disallowNonAscii = libraryPreferences.disallowNonAsciiFilenames.get()
        return listOf(
            getMangaDirName(mangaTitle, sourceId, disallowNonAscii),
            legacyDirName(mangaTitle, disallowNonAscii),
            getMangaDirName(mangaTitle, sourceId, !disallowNonAscii),
            legacyDirName(mangaTitle, !disallowNonAscii),
        ).distinct()
    }

    private fun hashedDirName(name: String, hashSeed: String, disallowNonAscii: Boolean): String {
        // Subtract 7 bytes for the hash and underscore
        val valid = DiskUtil.buildValidFilename(name, DiskUtil.MAX_FILE_NAME_BYTES - 7, disallowNonAscii)
        return valid + "_" + md5(hashSeed).take(6)
    }

    private fun legacyDirName(name: String, disallowNonAscii: Boolean): String {
        return DiskUtil.buildValidFilename(name, disallowNonAscii = disallowNonAscii)
    }

    /**
     * Returns the chapter directory name for a chapter.
     *
     * @param chapterName the name of the chapter to query.
     * @param chapterScanlator scanlator of the chapter to query.
     * @param chapterUrl url of the chapter to query.
     */
    fun getChapterDirName(
        chapterName: String,
        chapterScanlator: String?,
        chapterUrl: String,
        disallowNonAsciiFilenames: Boolean = libraryPreferences.disallowNonAsciiFilenames.get(),
        @Suppress("UNUSED_PARAMETER") enableChapterNameHash: Boolean = libraryPreferences.enableChapterNameHash.get(),
    ): String {
        // Always hashed: without it, chapters sharing name and scanlator but
        // not URL share one folder. Unhashed names stay readable as legacy
        // variants in getValidChapterDirNames.
        return ChapterDirNameParts(chapterName, chapterScanlator, chapterUrl)
            .dirName(disallowNonAsciiFilenames, enableHash = true)
    }

    /**
     * Returns list of names that might have been previously used as
     * the directory name for a chapter.
     * Add to this list if naming pattern ever changes.
     */
    private fun getLegacyChapterDirNames(parts: ChapterDirNameParts): List<String> {
        val chapterNameV1 = DiskUtil.buildValidFilename(
            when {
                !parts.chapterScanlator.isNullOrBlank() -> "${parts.chapterScanlator}_${parts.chapterName}"
                else -> parts.chapterName
            },
        )

        // Generate all possible legacy directory name variations by combining
        // different states of non-ASCII filenames and chapter name hash settings.
        // This ensures that chapters downloaded under any past configuration
        // combination can still be successfully found.
        // Hashed variants first: an unhashed folder can belong to another
        // chapter with the same name, so it is only a last resort
        val booleanPairPermutation = listOf(false to true, true to true, false to false, true to false)
        val othersChapterDirNames = booleanPairPermutation
            .map { (disallowNonAsciiFilenames, enableChapterNameHash) ->
                parts.dirName(disallowNonAsciiFilenames, enableChapterNameHash, applyBlankNameHash = false)
            }
        val splitChapterDirNames = booleanPairPermutation
            .map { (disallowNonAsciiFilenames, enableChapterNameHash) ->
                parts.splitDirName(disallowNonAsciiFilenames, enableChapterNameHash, sanitizeScanlator = true)
            }

        // Scanlators weren't sanitized for a while. One with a "/" nested its folder, so it was never found anyway.
        val scanlator = parts.chapterScanlator
        val unsanitizedScanlatorChapterDirNames = if (scanlator != null && '/' !in scanlator) {
            booleanPairPermutation.map { (disallowNonAsciiFilenames, enableChapterNameHash) ->
                parts.splitDirName(disallowNonAsciiFilenames, enableChapterNameHash, sanitizeScanlator = false)
            }
        } else {
            emptyList()
        }

        return buildList {
            addAll(othersChapterDirNames)
            addAll(splitChapterDirNames)
            addAll(unsanitizedScanlatorChapterDirNames)
            // Chapter name without hash (unable to handle duplicate
            // chapter names)
            add(chapterNameV1)
        }.filter {
            // A split name past the filesystem limit could never have been created
            it.toByteArray(Charsets.UTF_8).size <= MAX_FILE_NAME_BYTES_LIMIT
        }.distinct()
    }

    fun isChapterDirNameChanged(oldChapter: Chapter, newChapter: Chapter): Boolean {
        return getChapterDirName(oldChapter.name, oldChapter.scanlator, oldChapter.url) !=
            getChapterDirName(newChapter.name, newChapter.scanlator, newChapter.url)
    }

    /**
     * Returns valid downloaded chapter directory names.
     *
     * @param chapter the domain chapter object.
     */
    fun getValidChapterDirNames(chapterName: String, chapterScanlator: String?, chapterUrl: String): List<String> {
        val parts = ChapterDirNameParts(chapterName, chapterScanlator, chapterUrl)
        val chapterDirName = parts.dirName(
            disallowNonAscii = libraryPreferences.disallowNonAsciiFilenames.get(),
            enableHash = true,
        )
        val legacyChapterDirNames = getLegacyChapterDirNames(parts)

        return buildList {
            // Folder of images
            add(chapterDirName)
            // Archived chapters
            add("$chapterDirName.cbz")

            // Any legacy names, hashed variants before unhashed ones so a
            // chapter's own folder wins over a shared legacy folder
            legacyChapterDirNames.forEach {
                add(it)
                add("$it.cbz")
            }
        }.distinct()
    }
}

private const val LIST_CHAPTER_DIRS_MIN_CHAPTERS = 50

// The longest name a filesystem accepts, in bytes
private const val MAX_FILE_NAME_BYTES_LIMIT = 255

private const val CHAPTER_DIR_LOOKUP_PARALLELISM = 8

private val chapterDirLookupDispatcher = Dispatchers.IO.limitedParallelism(CHAPTER_DIR_LOOKUP_PARALLELISM)

/**
 * The parts of a chapter's directory name, each computed once however many name variations are built from them.
 */
private class ChapterDirNameParts(chapterName: String, val chapterScanlator: String?, private val chapterUrl: String) {

    private val isBlankName = chapterName.isBlank()

    /** The chapter name, or a placeholder when it's blank. */
    val chapterName = chapterName.ifBlank { "Chapter" }

    private val hashSuffix by lazy(LazyThreadSafetyMode.NONE) { "_${md5(chapterUrl).take(6)}" }

    private val sanitizedScanlator by lazy(LazyThreadSafetyMode.NONE) {
        chapterScanlator?.let { DiskUtil.buildValidFilename(it) }
    }

    private val validDirNames = arrayOfNulls<String>(2)

    private val validChapterNames = arrayOfNulls<String>(2)

    fun dirName(disallowNonAscii: Boolean, enableHash: Boolean, applyBlankNameHash: Boolean = true): String {
        val index = if (disallowNonAscii) 1 else 0
        val dirName = validDirNames[index]
            // The scanlator and the name are made valid together, as every version before 0.21.0 did
            ?: DiskUtil.buildValidFilename(
                if (chapterScanlator.isNullOrBlank()) chapterName else "${chapterScanlator}_$chapterName",
                // Subtract 7 bytes for hash and underscore, 4 bytes for .cbz
                DiskUtil.MAX_FILE_NAME_BYTES - 11,
                disallowNonAscii,
            )
                .also { validDirNames[index] = it }
        // A blank name carries no identity of its own, so every blank chapter would share the
        // placeholder folder; the hash is what tells them apart even when hashes are off
        return if (enableHash || (applyBlankNameHash && isBlankName)) dirName + hashSuffix else dirName
    }

    /**
     * The name 0.21.0 and 0.21.1 gave a chapter, which made only the chapter name valid and so differs for names
     * starting with a space or dot, long names, and non-ASCII scanlators.
     */
    fun splitDirName(disallowNonAscii: Boolean, enableHash: Boolean, sanitizeScanlator: Boolean): String {
        return buildString {
            if (!chapterScanlator.isNullOrBlank()) {
                // A "/" in the scanlator would otherwise nest the chapter in a folder of its own
                append(if (sanitizeScanlator) sanitizedScanlator else chapterScanlator)
                append("_")
            }
            append(validChapterName(disallowNonAscii))
            if (enableHash) append(hashSuffix)
        }
    }

    private fun validChapterName(disallowNonAscii: Boolean): String {
        val index = if (disallowNonAscii) 1 else 0
        return validChapterNames[index]
            // Subtract 7 bytes for hash and underscore, 4 bytes for .cbz
            ?: DiskUtil.buildValidFilename(chapterName, DiskUtil.MAX_FILE_NAME_BYTES - 11, disallowNonAscii)
                .also { validChapterNames[index] = it }
    }
}

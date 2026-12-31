package eu.kanade.tachiyomi.ui.download

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesIntoMap
import dev.zacsweers.metro.Inject
import dev.zacsweers.metrox.viewmodel.ViewModelKey
import eu.kanade.tachiyomi.data.download.DownloadManager
import eu.kanade.tachiyomi.data.download.model.Download
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.WhileSubscribed
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlin.time.Duration.Companion.seconds

@Inject
@ViewModelKey
@ContributesIntoMap(AppScope::class)
class DownloadQueueViewModel(
    private val downloadManager: DownloadManager,
) : ViewModel() {

    val state: StateFlow<List<DownloadQueueSection>> = downloadManager.queueState
        .map { downloads -> downloads.toSections() }
        .flowOn(Dispatchers.Default)
        // Seeded from the queue as it already is, so entering doesn't flash "no downloads"
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5.seconds),
            downloadManager.queueState.value.toSections(),
        )

    val isDownloaderRunning = downloadManager.isDownloaderRunning
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5.seconds), downloadManager.isDownloaderRunningNow)

    private fun List<Download>.toSections(): List<DownloadQueueSection> {
        // By id: two instances of one source must not produce two sections
        // with the same Lazy key
        return groupBy { it.source.id }
            .map { (sourceId, downloads) ->
                DownloadQueueSection(sourceId, downloads.first().source.name, downloads)
            }
    }

    fun startDownloads() {
        downloadManager.startDownloads()
    }

    fun pauseDownloads() {
        viewModelScope.launch { downloadManager.pauseDownloads() }
    }

    fun clearQueue() {
        viewModelScope.launch { downloadManager.clearQueue() }
    }

    fun reorder(downloads: List<Download>) {
        viewModelScope.launch { downloadManager.reorderQueue(downloads) }
    }

    fun cancel(downloads: List<Download>) {
        viewModelScope.launch { downloadManager.cancelQueuedDownloads(downloads) }
    }

    /**
     * Moves [download] to the top or bottom of its section.
     */
    fun move(download: Download, toTop: Boolean) {
        // Read the queue itself, not the WhileSubscribed snapshot, which can be stale
        val queue = downloadManager.queueState.value
        val section = queue.filter { it.source.id == download.source.id }
        val others = queue.filter { it.source.id != download.source.id }
        val moved = section.filterNot { it === download }
        reorder((if (toTop) listOf(download) + moved else moved + download) + others)
    }

    fun retry(download: Download) {
        viewModelScope.launch { downloadManager.startDownloadNow(download.chapter.id) }
    }

    /**
     * Moves all the downloads of the manga of [download] to the top or bottom of the queue.
     */
    fun moveSeries(download: Download, toTop: Boolean) {
        val (selectedSeries, otherSeries) = downloadManager.queueState.value
            .partition { it.manga.id == download.manga.id }
        reorder(if (toTop) selectedSeries + otherSeries else otherSeries + selectedSeries)
    }

    fun cancelSeries(download: Download) {
        val allDownloadsForSeries = downloadManager.queueState.value
            .filter { it.manga.id == download.manga.id }
        if (allDownloadsForSeries.isNotEmpty()) {
            cancel(allDownloadsForSeries)
        }
    }

    /**
     * Sorts the downloads of every section by [selector].
     */
    fun <R : Comparable<R>> reorderQueue(selector: (Download) -> R?, reverse: Boolean = false) {
        reorder(
            downloadManager.queueState.value
                .groupBy { it.source.id }
                .values
                .flatMap { section ->
                    section.sortedBy(selector).let { if (reverse) it.reversed() else it }
                },
        )
    }
}

/**
 * Downloads of the queue from one source.
 */
@Immutable
data class DownloadQueueSection(
    val id: Long,
    val name: String,
    val downloads: List<Download>,
)

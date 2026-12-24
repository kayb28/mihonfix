package mihon.feature.census

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesIntoMap
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.binding
import dev.zacsweers.metrox.viewmodel.ViewModelKey
import eu.kanade.tachiyomi.source.online.HttpSource
import fork.core.census.SourceCensusClass
import fork.core.census.SourceCensusPolicy
import fork.core.census.SourceCensusProbe
import fork.core.census.SourceCensusReport
import fork.core.census.SourceCensusReportRow
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import tachiyomi.domain.source.service.SourceManager
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** One censused source: its identity plus the probe of its home page and the policy's class. */
data class SourceCensusRow(
    val sourceId: Long,
    val name: String,
    val lang: String,
    val probe: SourceCensusProbe,
    val censusClass: SourceCensusClass,
    val screenshotFile: String? = null,
    val secondPass: Boolean = false,
)

data class SourceCensusState(
    val rows: List<SourceCensusRow> = emptyList(),
    val running: Boolean = false,
    val done: Int = 0,
    val total: Int = 0,
    /** Name of the source whose site is loading right now, for the progress line. */
    val currentSource: String? = null,
)

/**
 * Censo de fuentes con WebView (owner's order, 2026-12-21): walks EVERY installed
 * online source — no language filter, this census is about what is installed, not
 * about what the searches use — and loads each one's home page in the screen's real
 * browser view through a [CensusProbeDriver]. Sources that share a home URL share
 * one load. The classification and the report live in fork-core
 * ([SourceCensusPolicy] / [SourceCensusReport]); this class only runs the loop.
 */
@Inject
@ViewModelKey
@ContributesIntoMap(AppScope::class, binding = binding<ViewModel>())
class SourceCensusViewModel(
    private val sourceManager: SourceManager,
) : ViewModel() {

    private val _state = MutableStateFlow(SourceCensusState())
    val state: StateFlow<SourceCensusState> = _state.asStateFlow()

    private var censusJob: Job? = null

    fun runCensus(driver: CensusProbeDriver, cacheDir: File? = null) {
        if (_state.value.running) return
        censusJob = viewModelScope.launch {
            val sources = sourceManager.getOnlineSources()
            val screenshotDir = cacheDir?.let { base ->
                withContext(Dispatchers.IO) {
                    runCatching {
                        File(base, SCREENSHOTS_DIR_NAME).apply {
                            mkdirs()
                            // Fresh run, fresh captures: the share flow zips whatever
                            // JPGs live here, so leftovers from a previous run must go.
                            listFiles()?.forEach { child -> if (child.isFile) child.delete() }
                        }
                    }.getOrNull()
                }
            }
            val usedScreenshotNames = mutableSetOf<String>()
            val retryGroups = mutableListOf<RetryGroup>()
            _state.update {
                it.copy(rows = emptyList(), running = true, done = 0, total = sources.size, currentSource = null)
            }
            try {
                for ((url, group) in sources.groupBy { it.baseUrl.trim() }) {
                    _state.update { it.copy(currentSource = group.first().name) }
                    val probe = probeOne(driver, url)
                    val censusClass = SourceCensusPolicy.classify(probe)
                    // No screenshot when the probe has no final URL: the view may be
                    // showing a foreign page (contaminated or stuck probe), and a photo
                    // of it would be attributed to this source — the exact failure the
                    // v2 driver was built to prevent for the text evidence.
                    val screenshotFile = if (
                        screenshotDir != null &&
                        probe.finalUrl != null &&
                        SourceCensusPolicy.needsScreenshot(censusClass)
                    ) {
                        captureAndSaveScreenshot(driver, screenshotDir, url, censusClass, usedScreenshotNames)
                    } else {
                        null
                    }
                    if (SourceCensusPolicy.isSecondPassRetryable(censusClass)) {
                        retryGroups.add(RetryGroup(url, group, screenshotFile))
                    }
                    _state.update { state ->
                        val newRows = group.map { source ->
                            SourceCensusRow(source.id, source.name, source.lang, probe, censusClass, screenshotFile)
                        }
                        state.copy(
                            rows = (state.rows + newRows).sortedWith(ROW_ORDER),
                            done = state.done + group.size,
                        )
                    }
                }

                for ((index, retryGroup) in retryGroups.withIndex()) {
                    if (index > 0) {
                        delay(SECOND_PASS_DELAY_MS)
                    }
                    _state.update { it.copy(currentSource = retryGroup.sources.first().name) }
                    val probe = probeOne(driver, retryGroup.url)
                    val censusClass = SourceCensusPolicy.classify(probe)
                    if (screenshotDir != null && retryGroup.previousScreenshotFile != null) {
                        deleteScreenshot(screenshotDir, retryGroup.previousScreenshotFile)
                        usedScreenshotNames.remove(retryGroup.previousScreenshotFile)
                    }
                    val screenshotFile = if (
                        screenshotDir != null &&
                        probe.finalUrl != null &&
                        SourceCensusPolicy.needsScreenshot(censusClass)
                    ) {
                        captureAndSaveScreenshot(
                            driver,
                            screenshotDir,
                            retryGroup.url,
                            censusClass,
                            usedScreenshotNames,
                        )
                    } else {
                        null
                    }
                    val groupIds = retryGroup.sources.mapTo(mutableSetOf()) { it.id }
                    _state.update { state ->
                        val replacementRows = retryGroup.sources.map { source ->
                            SourceCensusRow(
                                sourceId = source.id,
                                name = source.name,
                                lang = source.lang,
                                probe = probe,
                                censusClass = censusClass,
                                screenshotFile = screenshotFile,
                                secondPass = true,
                            )
                        }
                        state.copy(
                            rows = (state.rows.filterNot { it.sourceId in groupIds } + replacementRows)
                                .sortedWith(ROW_ORDER),
                        )
                    }
                }
            } finally {
                _state.update { it.copy(running = false, currentSource = null) }
            }
        }
    }

    fun stopCensus() {
        censusJob?.cancel()
    }

    /** The shareable plain-text report of the current rows, for the screen's share button. */
    fun buildReport(): String {
        val generatedAt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date())
        return SourceCensusReport.format(
            generatedAt = generatedAt,
            rows = _state.value.rows.map {
                SourceCensusReportRow(
                    name = it.name,
                    lang = it.lang,
                    probe = it.probe,
                    censusClass = it.censusClass,
                    screenshotFile = it.screenshotFile,
                    secondPass = it.secondPass,
                )
            },
        )
    }

    private suspend fun probeOne(driver: CensusProbeDriver, url: String): SourceCensusProbe {
        if (url.isBlank()) return SourceCensusProbe(requestedUrl = url)
        return try {
            driver.probe(url)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            SourceCensusProbe(
                requestedUrl = url,
                errorMessage = "${e.javaClass.simpleName}: ${e.message}",
            )
        }
    }

    private suspend fun captureAndSaveScreenshot(
        driver: CensusProbeDriver,
        dir: File,
        url: String,
        censusClass: SourceCensusClass,
        usedNames: MutableSet<String>,
    ): String? {
        val bytes = try {
            driver.captureScreenshot()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            null
        } ?: return null
        val fileName = nextScreenshotFileName(url, censusClass, usedNames)
        return try {
            withContext(Dispatchers.IO) {
                File(dir, fileName).writeBytes(bytes)
            }
            usedNames.add(fileName)
            fileName
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            null
        }
    }

    private suspend fun deleteScreenshot(dir: File, fileName: String) {
        try {
            withContext(Dispatchers.IO) {
                File(dir, fileName).delete()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            // Best effort: a leftover capture is cosmetic, a failed delete never stops the census.
        }
    }

    private fun nextScreenshotFileName(
        url: String,
        censusClass: SourceCensusClass,
        usedNames: Set<String>,
    ): String {
        val baseName = "${sanitizeHost(url)}-${censusClass.name.lowercase(Locale.ROOT)}"
        var candidate = "$baseName.jpg"
        var suffix = 2
        while (candidate in usedNames) {
            candidate = "$baseName-$suffix.jpg"
            suffix++
        }
        return candidate
    }

    private fun sanitizeHost(url: String): String {
        val withoutScheme = url.substringAfter("://", url)
        val authority = withoutScheme
            .substringBefore("/")
            .substringBefore("?")
            .substringBefore("#")
            .substringBefore(":")
            .lowercase(Locale.ROOT)
            .removePrefix("www.")
        return authority
            .replace(NON_FILENAME_CHARS, "_")
            .trim('.', '-', '_')
            .ifBlank { "sin-host" }
    }

    private data class RetryGroup(
        val url: String,
        val sources: List<HttpSource>,
        val previousScreenshotFile: String?,
    )

    companion object {
        private const val SCREENSHOTS_DIR_NAME = "censo-capturas"
        private const val SECOND_PASS_DELAY_MS = 500L
        private val NON_FILENAME_CHARS = Regex("[^a-z0-9.-]")

        /** Problems first (taken and parked lead), healthy loads last; name inside each group. */
        private val ROW_ORDER: Comparator<SourceCensusRow> =
            compareBy<SourceCensusRow> { classRank(it.censusClass) }
                .thenBy { it.name.lowercase() }

        private fun classRank(censusClass: SourceCensusClass): Int = when (censusClass) {
            SourceCensusClass.TOMADA -> 0
            SourceCensusClass.ESTACIONADA -> 1
            SourceCensusClass.ERROR -> 2
            SourceCensusClass.TIMEOUT -> 3
            SourceCensusClass.DESAFIO -> 4
            SourceCensusClass.REDIRIGE -> 5
            SourceCensusClass.SIN_SITIO -> 6
            SourceCensusClass.CARGO -> 7
        }
    }
}

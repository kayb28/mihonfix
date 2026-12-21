package mihon.feature.census

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesIntoMap
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.binding
import dev.zacsweers.metrox.viewmodel.ViewModelKey
import fork.core.census.SourceCensusClass
import fork.core.census.SourceCensusPolicy
import fork.core.census.SourceCensusProbe
import fork.core.census.SourceCensusReport
import fork.core.census.SourceCensusReportRow
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import tachiyomi.domain.source.service.SourceManager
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

    fun runCensus(driver: CensusProbeDriver) {
        if (_state.value.running) return
        censusJob = viewModelScope.launch {
            val sources = sourceManager.getOnlineSources()
            _state.update {
                it.copy(rows = emptyList(), running = true, done = 0, total = sources.size, currentSource = null)
            }
            try {
                for ((url, group) in sources.groupBy { it.baseUrl.trim() }) {
                    _state.update { it.copy(currentSource = group.first().name) }
                    val probe = probeOne(driver, url)
                    val censusClass = SourceCensusPolicy.classify(probe)
                    _state.update { state ->
                        val newRows = group.map { source ->
                            SourceCensusRow(source.id, source.name, source.lang, probe, censusClass)
                        }
                        state.copy(
                            rows = (state.rows + newRows).sortedWith(ROW_ORDER),
                            done = state.done + group.size,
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
                SourceCensusReportRow(it.name, it.lang, it.probe, it.censusClass)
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

    companion object {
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

package mihon.feature.textprobe

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesIntoMap
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.binding
import dev.zacsweers.metrox.viewmodel.ViewModelKey
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.network.GET
import eu.kanade.tachiyomi.network.awaitSuccess
import eu.kanade.tachiyomi.source.model.MangasPage
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.source.online.HttpSource
import fork.core.sources.TextChapterProbePolicy
import fork.core.sources.TextChapterProbeReport
import fork.core.sources.TextProbeOutcome
import fork.core.sources.TextProbeSourceResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import tachiyomi.domain.source.service.SourceManager

/** One probed source: its identity plus the fork-core result the report is built from. */
data class TextProbeRow(
    val sourceId: Long,
    val name: String,
    val lang: String,
    val result: TextProbeSourceResult,
)

data class TextChapterProbeState(
    val rows: List<TextProbeRow> = emptyList(),
    val running: Boolean = false,
    val done: Int = 0,
    val total: Int = 0,
    /** Name of the source being probed right now (last one started), for the progress line. */
    val currentSource: String? = null,
)

/**
 * Sondeo de capítulos de texto: measures, per active source, whether chapters whose
 * page list comes back empty actually hide prose (a text-only novel chapter) behind
 * that error. It changes NO app behaviour: it only calls the source directly (never
 * the reader, the library, the history, the downloads or the chapter cache) and
 * produces a shareable report.
 *
 * Candidate door order (owner's amendment, 2026-12-26): search for «novela» first —
 * many sites put the word in the title — then Popular, then Latest.
 */
@Inject
@ViewModelKey
@ContributesIntoMap(AppScope::class, binding = binding<ViewModel>())
class TextChapterProbeViewModel(
    private val sourceManager: SourceManager,
    private val sourcePreferences: SourcePreferences,
) : ViewModel() {

    private val _state = MutableStateFlow(TextChapterProbeState())
    val state: StateFlow<TextChapterProbeState> = _state.asStateFlow()

    private var probeJob: Job? = null

    fun runProbe() {
        // D-22/FIJO-256-02: CAS claim with no side-effect inside update
        // (its lambda may run more than once under contention).
        while (true) {
            val current = _state.value
            if (current.running) return
            if (_state.compareAndSet(current, current.copy(running = true))) break
        }
        probeJob = viewModelScope.launch {
            // Same set as the source status probe: the online sources in the
            // languages the user reads, read fresh on every run.
            val enabledLanguages = sourcePreferences.enabledLanguages.get()
            val sources = sourceManager.getOnlineSources().filter {
                it.lang in enabledLanguages
            }
            _state.update {
                it.copy(rows = emptyList(), running = true, done = 0, total = sources.size, currentSource = null)
            }
            try {
                supervisorScope {
                    val semaphore = Semaphore(MAX_PARALLEL_SOURCES)
                    sources.map { source ->
                        // Off the main thread, like the source probe: several extensions
                        // fetch with a blocking call and Android kills those on the UI
                        // thread (NetworkOnMainThreadException, device run 2026-12-16).
                        async(Dispatchers.IO) {
                            semaphore.withPermit {
                                _state.update { it.copy(currentSource = source.name) }
                                probeSource(source)
                            }
                        }
                    }.awaitAll()
                }
            } finally {
                _state.update { it.copy(running = false, currentSource = null) }
            }
        }
    }

    fun stopProbe() {
        probeJob?.cancel()
    }

    /** The shareable plain-text report of the current rows, for the screen's share button. */
    fun buildReport(): String = TextChapterProbeReport.build(
        _state.value.rows.map { it.result },
    )

    private suspend fun probeSource(source: HttpSource) {
        val result = runSourceProbe(source)
        val row = TextProbeRow(
            sourceId = source.id,
            name = source.name,
            lang = source.lang,
            result = result,
        )
        _state.update { state ->
            state.copy(
                // D-22: duplicate sourceId replaces, never duplicates keys.
                rows = (state.rows.filterNot { it.sourceId == row.sourceId } + row)
                    .sortedWith(ROW_ORDER),
                done = state.done + 1,
            )
        }
    }

    private suspend fun runSourceProbe(source: HttpSource): TextProbeSourceResult {
        val gateFailures = mutableListOf<String>()

        suspend fun tryGate(gate: String, call: suspend () -> MangasPage): SManga? {
            val page = try {
                withTimeoutOrNull(GATE_TIMEOUT_MS) { call() }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                gateFailures += "$gate: ${e.javaClass.simpleName}: ${e.message ?: "sin mensaje"}"
                return null
            }
            if (page == null) {
                gateFailures += "$gate: Timeout tras ${GATE_TIMEOUT_MS / 1000} s"
                return null
            }
            if (page.mangas.isEmpty()) {
                gateFailures += "$gate: sin resultados"
                return null
            }
            return page.mangas.first()
        }

        val candidate: SManga?
        val gate: String
        val fromSearch = tryGate(GATE_SEARCH) {
            source.getSearchManga(1, SEARCH_QUERY, source.getFilterList())
        }
        if (fromSearch != null) {
            candidate = fromSearch
            gate = GATE_SEARCH
        } else {
            val fromPopular = tryGate(GATE_POPULAR) { source.getPopularManga(1) }
            if (fromPopular != null) {
                candidate = fromPopular
                gate = GATE_POPULAR
            } else {
                val fromLatest = tryGate(GATE_LATEST) { source.getLatestUpdates(1) }
                candidate = fromLatest
                gate = if (fromLatest != null) GATE_LATEST else ""
            }
        }

        if (candidate == null) {
            return TextProbeSourceResult(
                sourceName = source.name,
                outcome = TextProbeOutcome.ERROR_SONDEO,
                chaptersProbed = 0,
                chaptersWithText = 0,
                detail = "Sin candidata; puertas intentadas: ${gateFailures.joinToString(" · ")}",
                gate = "",
                candidateTitle = "",
            )
        }

        // Deviation from the original spec, forced by this base (v0.21.3): the Source
        // interface has NO getChapterList — chapters come from getMangaUpdate with
        // fetchChapters = true (CatalogueSource.getMangaUpdate delegates to
        // fetchChapterList). See SMangaUpdate.chapters.
        val chapters: List<SChapter> = try {
            val update = withTimeoutOrNull(GATE_TIMEOUT_MS) {
                source.getMangaUpdate(candidate, emptyList(), fetchDetails = false, fetchChapters = true)
            }
            if (update == null) {
                return errorResult(
                    source = source,
                    gate = gate,
                    candidate = candidate,
                    detail = "Lista de capítulos: Timeout tras ${GATE_TIMEOUT_MS / 1000} s",
                )
            }
            update.chapters
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            return errorResult(
                source = source,
                gate = gate,
                candidate = candidate,
                detail = "Lista de capítulos: ${e.javaClass.simpleName}: ${e.message ?: "sin mensaje"}",
            )
        }

        if (chapters.isEmpty()) {
            return TextProbeSourceResult(
                sourceName = source.name,
                outcome = TextProbeOutcome.SIN_CAPITULOS,
                chaptersProbed = 0,
                chaptersWithText = 0,
                detail = "La candidata «${candidate.title}» no devolvió capítulos",
                gate = gate,
                candidateTitle = candidate.title,
            )
        }

        val sampled = sampleChapters(chapters)
        var withPages = 0
        var emptyNoProse = 0
        var chapterErrors = 0
        var chaptersProbed = 0
        var chaptersWithText = 0
        val details = mutableListOf<String>()
        for (chapter in sampled) {
            when (val outcome = probeChapter(source, chapter)) {
                is ChapterOutcome.WithPages -> {
                    chaptersProbed++
                    withPages++
                }
                is ChapterOutcome.WithText -> {
                    chaptersProbed++
                    chaptersWithText++
                    details += "«${chapter.name}»: texto (${outcome.detail})"
                }
                ChapterOutcome.EmptyNoProse -> {
                    chaptersProbed++
                    emptyNoProse++
                }
                is ChapterOutcome.Error -> {
                    chapterErrors++
                    details += "«${chapter.name}»: error (${outcome.detail})"
                }
            }
        }

        val summary = "con páginas: $withPages · vacíos sin prosa: $emptyNoProse · errores: $chapterErrors"
        if (chaptersProbed == 0) {
            // Every sampled chapter failed: that is a probe error for this
            // source, not evidence of "no text" (review finding D1).
            return errorResult(
                source = source,
                gate = gate,
                candidate = candidate,
                detail = "Los ${sampled.size} capítulos muestreados fallaron ($summary)",
            )
        }
        return TextProbeSourceResult(
            sourceName = source.name,
            outcome = if (chaptersWithText >= 1) TextProbeOutcome.CON_TEXTO else TextProbeOutcome.SIN_TEXTO,
            chaptersProbed = chaptersProbed,
            chaptersWithText = chaptersWithText,
            detail = (listOf(summary) + details).joinToString(" · "),
            gate = gate,
            candidateTitle = candidate.title,
        )
    }

    private fun errorResult(
        source: HttpSource,
        gate: String,
        candidate: SManga,
        detail: String,
    ): TextProbeSourceResult = TextProbeSourceResult(
        sourceName = source.name,
        outcome = TextProbeOutcome.ERROR_SONDEO,
        chaptersProbed = 0,
        chaptersWithText = 0,
        detail = detail,
        gate = gate,
        candidateTitle = candidate.title,
    )

    /** First (newest), middle and last (oldest) chapter, deduplicated on short lists. */
    private fun sampleChapters(chapters: List<SChapter>): List<SChapter> {
        val indices = linkedSetOf(0, chapters.size / 2, chapters.lastIndex)
        return indices.map { chapters[it] }
    }

    private sealed interface ChapterOutcome {
        data class WithPages(val count: Int) : ChapterOutcome
        data class WithText(val detail: String) : ChapterOutcome
        data object EmptyNoProse : ChapterOutcome
        data class Error(val detail: String) : ChapterOutcome
    }

    private suspend fun probeChapter(source: HttpSource, chapter: SChapter): ChapterOutcome {
        val outcome = withTimeoutOrNull(CHAPTER_TIMEOUT_MS) {
            probeChapterInner(source, chapter)
        }
        return outcome ?: ChapterOutcome.Error("Timeout tras ${CHAPTER_TIMEOUT_MS / 1000} s")
    }

    private suspend fun probeChapterInner(source: HttpSource, chapter: SChapter): ChapterOutcome {
        val pages = try {
            // The call the reader makes (HttpPageLoader), but direct: the
            // reader consults ChapterCache first and only falls back to the
            // source on a cache miss; this probe always calls the source
            // itself, never the cache (by spec).
            source.getPageList(chapter)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            return ChapterOutcome.Error("${e.javaClass.simpleName}: ${e.message ?: "sin mensaje"}")
        }
        if (pages.isNotEmpty()) {
            return ChapterOutcome.WithPages(pages.size)
        }
        // Empty page list: fetch the chapter page's HTML the way the source itself
        // would. pageListRequest is protected in HttpSource, so its default form is
        // rebuilt from the accessible pieces (client, headers, baseUrl):
        // GET(baseUrl + chapter.url, headers) — HttpSource.pageListRequest's default.
        val html = try {
            val request = GET(
                eu.kanade.tachiyomi.ui.reader.loader.TextChapterRescue.joinUrl(source.baseUrl, chapter.url),
                source.headers,
            )
            source.client.newCall(request).awaitSuccess().use { response ->
                response.peekBody(2_000_000L).string()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            return ChapterOutcome.Error("HTML: ${e.javaClass.simpleName}: ${e.message ?: "sin mensaje"}")
        }
        // D-13: a classifier failure is this source's error, not the probe's.
        val verdict = try {
            TextChapterProbePolicy.classifyHtml(html)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            return ChapterOutcome.Error("clasificación: ${e.javaClass.simpleName}")
        }
        return if (verdict.hasProse) {
            ChapterOutcome.WithText(
                "párrafos: ${verdict.paragraphs} · caracteres: ${verdict.substantiveChars}" +
                    (verdict.container?.let { " · contenedor: $it" } ?: ""),
            )
        } else {
            ChapterOutcome.EmptyNoProse
        }
    }

    companion object {
        /** Owner's amendment (2026-12-26): the search door's keyword — sites put it in the title. */
        private const val SEARCH_QUERY = "novela"

        private const val GATE_SEARCH = "busqueda-novela"
        private const val GATE_POPULAR = "populares"
        private const val GATE_LATEST = "ultimos"

        /** Per-gate ceiling, aligned with the source probe's per-attempt timeout. */
        private const val GATE_TIMEOUT_MS = 45_000L

        /** Per-chapter ceiling (page list plus, when empty, the HTML fetch and classification). */
        private const val CHAPTER_TIMEOUT_MS = 30_000L

        /** Sources probed in parallel — the same fan-out as the source status probe. */
        private const val MAX_PARALLEL_SOURCES = 5

        /** Text first (the finding), then no-text, no-chapters and probe errors; name inside each group. */
        private val ROW_ORDER: Comparator<TextProbeRow> =
            compareBy<TextProbeRow> { outcomeRank(it.result.outcome) }
                .thenBy { it.name.lowercase() }

        private fun outcomeRank(outcome: TextProbeOutcome): Int = when (outcome) {
            TextProbeOutcome.CON_TEXTO -> 0
            TextProbeOutcome.SIN_TEXTO -> 1
            TextProbeOutcome.SIN_CAPITULOS -> 2
            TextProbeOutcome.ERROR_SONDEO -> 3
        }
    }
}

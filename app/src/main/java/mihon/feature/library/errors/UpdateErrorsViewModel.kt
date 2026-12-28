package mihon.feature.library.errors

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesIntoMap
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.binding
import dev.zacsweers.metrox.viewmodel.ViewModelKey
import eu.kanade.tachiyomi.data.library.UpdateError
import eu.kanade.tachiyomi.data.library.UpdateErrorStore
import fork.core.library.errors.RetryErrorsPolicy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import mihon.domain.source.interactor.UpdateMangaFromRemote
import tachiyomi.domain.manga.interactor.GetManga
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.source.service.SourceManager

data class ErrorMangaItem(
    val manga: Manga,
    val error: UpdateError,
)

data class SourceErrorGroup(
    // Auditoría E, alto 6: la identidad del grupo es el sourceId, no el nombre —
    // dos fuentes con el mismo nombre visible generaban dos grupos con la misma
    // clave de LazyColumn y la pantalla crasheaba.
    val sourceId: Long,
    val sourceName: String,
    val brokenLinkErrors: List<ErrorMangaItem>,
    val temporaryErrors: List<ErrorMangaItem>,
)

data class UpdateErrorsState(
    val isLoading: Boolean = true,
    val totalBrokenLinks: Int = 0,
    val totalTemporary: Int = 0,
    val groups: List<SourceErrorGroup> = emptyList(),
)

@Inject
@ViewModelKey
@ContributesIntoMap(AppScope::class, binding = binding<ViewModel>())
class UpdateErrorsViewModel(
    private val updateErrorStore: UpdateErrorStore,
    private val getManga: GetManga,
    private val sourceManager: SourceManager,
    private val updateMangaFromRemote: UpdateMangaFromRemote,
) : ViewModel() {

    private val _state = MutableStateFlow(UpdateErrorsState())
    val state: StateFlow<UpdateErrorsState> = _state.asStateFlow()

    // T-B (PROMPT 9): the "Reintentar títulos con error" pass. One batch per press,
    // scoped to the error IDs snapshotted at press time; the button re-enables when it
    // ends. Successes leave the list by themselves (UpdateMangaFromRemote calls
    // removeErrorsForManga on success); failures stay refreshed by errorsFlow.
    private val _retryPass = MutableStateFlow<RetryErrorsPolicy.Pass?>(null)
    val retryPass: StateFlow<RetryErrorsPolicy.Pass?> = _retryPass.asStateFlow()

    // T-C (3), T-X6: end-of-pass notice «N reintentados: M bien, K siguen fallando».
    // The notice travels with a monotonic seq: the screen keys its effect on the IDENTITY
    // of the summary (RetryErrorsPolicy.summaryIdentity), not on the rendered text, so
    // two consecutive passes with the same numbers both notify.
    data class PassSummaryEvent(val seq: Long, val summary: RetryErrorsPolicy.PassSummary)

    private var summarySeq = 0L

    private val _lastSummary = MutableStateFlow<PassSummaryEvent?>(null)
    val lastSummary: StateFlow<PassSummaryEvent?> = _lastSummary.asStateFlow()

    /** T-C (3): the screen acknowledges the notice so it does not re-show on rotation. */
    fun onSummaryShown() {
        _lastSummary.value = null
    }

    // T-C (2): ids currently shown on screen (favorites only). The pass must retry
    // exactly this set, not the raw store snapshot. T-X5: @Volatile — written from the
    // errorsFlow collector on Dispatchers.IO and read from the UI thread.
    @Volatile
    private var visibleIds: Set<Long> = emptySet()

    // T-X5: one explicit «nada que reintentar» notice per empty-scope press. The seq is
    // monotonic so two presses in a row both notify (a Boolean key would collapse them).
    private val _nothingToRetrySeq = MutableStateFlow(0L)
    val nothingToRetrySeq: StateFlow<Long> = _nothingToRetrySeq.asStateFlow()

    /** T-X5: the screen acknowledges the notice so it does not re-show on rotation. */
    fun onNothingToRetryShown() {
        _nothingToRetrySeq.value = 0L
    }

    fun retryButtonVisible(): Boolean =
        RetryErrorsPolicy.retryButtonVisible(updateErrorStore.getErrorMangaIds(), visibleIds)

    fun retryButtonEnabled(): Boolean =
        RetryErrorsPolicy.buttonEnabled(_retryPass.value)

    fun retryErrorMangas() {
        // T-C (2): scope = exactly the visible list. T-X5: an empty scope shows an
        // explicit «nada que reintentar» notice instead of opening a 0/0/0 pass.
        val scope = RetryErrorsPolicy.passScope(updateErrorStore.getErrorMangaIds(), visibleIds)
        if (scope.isEmpty()) {
            _nothingToRetrySeq.value += 1
            return
        }
        val pass = RetryErrorsPolicy.beginPass(scope, _retryPass.value) ?: return
        _retryPass.value = pass
        viewModelScope.launch(Dispatchers.IO) {
            val results = mutableMapOf<Long, RetryErrorsPolicy.FreshError?>()
            try {
                for (mangaId in pass.targetIds) {
                    val manga = getManga.await(mangaId) ?: continue
                    // Success self-cleans the manga's errors inside UpdateMangaFromRemote;
                    // a failure leaves a fresh error in the store (errorsFlow refreshes UI).
                    // T-X1: the interactor never THROWS — it returns Result.failure — so
                    // the real failure is the exception OF THE RETURNED Result. runCatching
                    // around it always succeeded and counted every outcome as ok. The
                    // try/catch stays as a guard so a thrown failure can never pass for ok.
                    val outcome = try {
                        updateMangaFromRemote(manga = manga, manualFetch = true).exceptionOrNull()
                    } catch (e: Exception) {
                        e
                    }
                    results[mangaId] = RetryErrorsPolicy.freshErrorOf(outcome)
                }
            } finally {
                // T-C (3): the notice counts every attempted manga, success or failure.
                summarySeq += 1
                _lastSummary.value = PassSummaryEvent(
                    seq = summarySeq,
                    summary = RetryErrorsPolicy.summarize(pass, results),
                )
                _retryPass.value = RetryErrorsPolicy.completePass(pass)
            }
        }
    }

    init {
        viewModelScope.launch(Dispatchers.IO) {
            updateErrorStore.errorsFlow.collectLatest { errors ->
                if (errors.isEmpty()) {
                    visibleIds = emptySet()
                    _state.update { UpdateErrorsState(isLoading = false) }
                    return@collectLatest
                }

                val mangaMap = errors.mapNotNull { err ->
                    getManga.await(err.mangaId)?.takeIf { it.favorite }?.let { err.mangaId to it }
                }.toMap()

                // T-C (2): keep the visible list in sync — the retry pass is scoped to it.
                visibleIds = mangaMap.keys

                val broken = mutableListOf<ErrorMangaItem>()
                val temporary = mutableListOf<ErrorMangaItem>()

                for (err in errors) {
                    val manga = mangaMap[err.mangaId] ?: continue
                    val item = ErrorMangaItem(manga, err)
                    if (err.type == UpdateError.ErrorType.BROKEN_LINK) {
                        broken.add(item)
                    } else {
                        temporary.add(item)
                    }
                }

                val allItems = broken + temporary
                val sourceIds = allItems.map { it.manga.source }.distinct()
                val groups = sourceIds.map { sourceId ->
                    val source = sourceManager.getOrStub(sourceId)
                    val sourceBroken = broken.filter { it.manga.source == sourceId }
                    val sourceTemp = temporary.filter { it.manga.source == sourceId }
                    SourceErrorGroup(
                        sourceId = sourceId,
                        sourceName = source.name.ifBlank { "Source ($sourceId)" },
                        brokenLinkErrors = sourceBroken,
                        temporaryErrors = sourceTemp,
                    )
                }.filter { it.brokenLinkErrors.isNotEmpty() || it.temporaryErrors.isNotEmpty() }

                _state.update {
                    UpdateErrorsState(
                        isLoading = false,
                        totalBrokenLinks = broken.size,
                        totalTemporary = temporary.size,
                        groups = groups,
                    )
                }
            }
        }
    }
}

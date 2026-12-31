package eu.kanade.tachiyomi.ui.browse.extension.details

import android.content.Context
import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Assisted
import dev.zacsweers.metro.AssistedFactory
import dev.zacsweers.metro.AssistedInject
import dev.zacsweers.metro.ContributesIntoMap
import dev.zacsweers.metrox.viewmodel.ManualViewModelAssistedFactory
import dev.zacsweers.metrox.viewmodel.ManualViewModelAssistedFactoryKey
import eu.kanade.domain.extension.interactor.ExtensionSourceItem
import eu.kanade.domain.extension.interactor.GetExtensionSources
import eu.kanade.domain.source.interactor.ToggleIncognito
import eu.kanade.domain.source.interactor.ToggleSource
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.extension.ExtensionManager
import eu.kanade.tachiyomi.extension.model.Extension
import eu.kanade.tachiyomi.network.NetworkHelper
import eu.kanade.tachiyomi.source.online.HttpSource
import eu.kanade.tachiyomi.ui.browse.source.DomainRuleUi
import eu.kanade.tachiyomi.util.system.LocaleHelper
import fork.core.source.DialogIdentity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.WhileSubscribed
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import logcat.LogPriority
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import tachiyomi.core.common.util.system.logcat
import kotlin.time.Duration.Companion.seconds

@AssistedInject
class ExtensionDetailsViewModel(
    @Assisted pkgName: String,
    private val context: Context,
    private val network: NetworkHelper,
    private val extensionManager: ExtensionManager,
    private val getExtensionSources: GetExtensionSources,
    private val toggleSource: ToggleSource,
    private val toggleIncognito: ToggleIncognito,
    private val preferences: SourcePreferences,
    // Fallo G (T-G): the SAME per-source domain rule store the sources tab's
    // "Editar dominio" entry uses — one store, no duplicate implementation (G2).
    private val domainOverrideStore: eu.kanade.tachiyomi.network.DomainOverrideStore,
) : ViewModel() {

    @AssistedFactory
    @ManualViewModelAssistedFactoryKey
    @ContributesIntoMap(AppScope::class)
    interface Factory : ManualViewModelAssistedFactory {
        fun create(pkgName: String): ExtensionDetailsViewModel
    }

    val state: StateFlow<State> = extensionManager.loadedExtensionsFlow
        .map { it.firstOrNull { extension -> extension.pkgName == pkgName } }
        .distinctUntilChanged()
        .flatMapLatest { extension ->
            if (extension == null) return@flatMapLatest flowOf(State.Uninstalled)
            combine(
                subscribeToSources(extension),
                preferences.incognitoExtensions.changes().map { pkgName in it }.distinctUntilChanged(),
            ) { (sources, sourcesFailed), isIncognito ->
                State.Success(
                    extension = extension,
                    isIncognito = isIncognito,
                    sources = sources,
                    sourcesFailed = sourcesFailed,
                )
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5.seconds), State.Loading)

    private val successState: State.Success?
        get() = state.value as? State.Success

    private fun subscribeToSources(
        extension: Extension.Loaded,
    ): Flow<Pair<List<ExtensionSourceItem>, Boolean>> {
        return getExtensionSources.subscribe(extension)
            .map { items ->
                items.sortedWith(
                    compareBy(
                        { !it.enabled },
                        { item ->
                            item.source.name.takeIf { item.labelAsName }
                                ?: LocaleHelper.getSourceDisplayName(item.source.lang, context).lowercase()
                        },
                    ),
                ) to false
            }
            .catch { throwable ->
                if (throwable is kotlinx.coroutines.CancellationException) throw throwable
                logcat(LogPriority.ERROR, throwable)
                // Distinguishable from an extension that genuinely has no sources
                emit(emptyList<ExtensionSourceItem>() to true)
            }
    }

    fun clearCookies() {
        val extension = successState?.extension ?: return
        // Medio 15: off the main thread, extension code inside the guard,
        // malformed URLs skipped instead of crashing the tap.
        viewModelScope.launch(Dispatchers.IO) {
            val urls = extension.sources.filterIsInstance<HttpSource>().flatMap { source ->
                listOfNotNull(
                    runCatching { source.baseUrl }.getOrNull(),
                    runCatching { source.getHomeUrl() }.getOrNull(),
                )
            }.filter { it.isNotEmpty() }.distinct()
            val cleared = urls.sumOf { url ->
                val httpUrl = url.toHttpUrlOrNull() ?: return@sumOf 0
                try {
                    network.cookieJar.remove(httpUrl)
                } catch (e: Exception) {
                    logcat(LogPriority.ERROR, e) { "Failed to clear cookies" }
                    0
                }
            }
            logcat { "Cleared $cleared cookies" }
        }
    }

    fun uninstallExtension() {
        val extension = successState?.extension ?: return
        extensionManager.uninstallExtension(extension)
    }

    fun toggleSource(sourceId: Long) {
        toggleSource.await(sourceId)
    }

    fun toggleSources(enable: Boolean) {
        successState?.extension?.sources
            ?.map { it.id }
            ?.let { toggleSource.await(it, enable) }
    }

    // Fallo G (T-G, G1): the "Editar dominio" section's rows — one per installed
    // source of this extension whose baseUrl resolves to an http(s) host, with the
    // active rule from the shared store. Computed per state emission; the store has
    // no change flow, so re-entering the screen refreshes what the section lists.
    private val domainRefresh = MutableStateFlow(0)
    val domainRefreshCount: StateFlow<Int> = domainRefresh.asStateFlow()

    fun domainRows(sources: List<ExtensionSourceItem>): List<DomainRuleUi.Row> =
        DomainRuleUi.rows(
            sources = sources.map {
                DomainRuleUi.SourceInput(it.source.id, runCatching { (it.source as? HttpSource)?.baseUrl }.getOrNull())
            },
            targetFor = domainOverrideStore::targetFor,
        )

    fun activeDomainRule(host: String): String? =
        DomainRuleUi.activeRuleLabel(host, domainOverrideStore::targetFor)

    /** Returns false when the rule was rejected, so the caller can tell the user. */
    fun saveDomainRule(fromHost: String, toHost: String): Boolean {
        if (!DialogIdentity.isValidHost(fromHost) || !DialogIdentity.isValidHost(toHost)) return false
        // Colisión #20↔#39 (misma clase que la de #22, resuelta al integrar): el piloto
        // T-15.10 (merge #39) movió DomainOverrideRule a fork.core.network — el FQN viejo
        // eu.kanade.tachiyomi.network compilaba en la rama de #20 (base pre-#39) pero no
        // en el árbol fusionado (Unresolved reference, run 46500527035).
        domainOverrideStore.upsert(fork.core.network.DomainOverrideRule(fromHost = fromHost, toHost = toHost))
        domainRefresh.update { it + 1 }
        return true
    }

    fun deleteDomainRule(fromHost: String) {
        domainOverrideStore.delete(fromHost)
        domainRefresh.update { it + 1 }
    }

    // Fallo G (T-G, G1): the host is resolved synchronously from the installed source's
    // baseUrl — unlike the sources tab, this screen always holds the real sources.
    data class EditDomainState(val sourceId: Long, val host: String)

    private val editDomain = MutableStateFlow<EditDomainState?>(null)
    val editDomainState: StateFlow<EditDomainState?> = editDomain.asStateFlow()

    fun showEditDomainDialog(source: ExtensionSourceItem) {
        val host = DomainRuleUi.hostOf((source.source as? HttpSource)?.baseUrl) ?: return
        editDomain.update { EditDomainState(sourceId = source.source.id, host = host) }
    }

    fun closeEditDomainDialog() {
        editDomain.update { null }
    }

    fun toggleIncognito(enable: Boolean) {
        successState?.extension?.pkgName?.let { packageName ->
            toggleIncognito.await(packageName, enable)
        }
    }

    sealed interface State {

        data object Loading : State

        data object Uninstalled : State

        @Immutable
        data class Success(
            val extension: Extension.Loaded,
            val isIncognito: Boolean,
            val sources: List<ExtensionSourceItem>,
            val sourcesFailed: Boolean = false,
        ) : State
    }
}

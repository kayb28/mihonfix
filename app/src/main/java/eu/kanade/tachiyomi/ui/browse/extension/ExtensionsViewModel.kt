package eu.kanade.tachiyomi.ui.browse.extension

import android.content.Context
import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.icerock.moko.resources.StringResource
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesIntoMap
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.binding
import dev.zacsweers.metrox.viewmodel.ViewModelKey
import eu.kanade.domain.base.BasePreferences
import eu.kanade.domain.extension.interactor.GetExtensionsByType
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.extension.ExtensionManager
import eu.kanade.tachiyomi.extension.model.Extension
import eu.kanade.tachiyomi.extension.model.InstallStep
import eu.kanade.tachiyomi.source.online.HttpSource
import eu.kanade.tachiyomi.util.system.LocaleHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.WhileSubscribed
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import tachiyomi.i18n.MR
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

@Inject
@ViewModelKey
@ContributesIntoMap(AppScope::class, binding = binding<ViewModel>())
class ExtensionsViewModel(
    private val preferences: SourcePreferences,
    basePreferences: BasePreferences,
    private val extensionManager: ExtensionManager,
    private val getExtensions: GetExtensionsByType,
    private val context: Context,
) : ViewModel() {

    private val currentDownloads = MutableStateFlow<Map<String, InstallStep>>(hashMapOf())

    // Public so BrowseTab's search bar can observe it without subscribing to the whole state.
    val searchQuery: StateFlow<String?>
        field = MutableStateFlow(null)

    // Public so the tab badge can observe it without subscribing to the whole state.
    val updatesCount = preferences.extensionUpdatesCount.changes()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5.seconds), 0)

    private val isRefreshing = MutableStateFlow(false)
    private val allExtensions = MutableStateFlow<List<Extension>>(emptyList())
    private val installsInFlight = mutableSetOf<String>()

    private fun extensionMapper(map: Map<String, InstallStep>): (Extension) -> ExtensionUiModel.Item = {
        ExtensionUiModel.Item(it, map[it.pkgName] ?: InstallStep.Idle)
    }

    @Suppress("LocalVariableName")
    private val items = combine(
        searchQuery
            // No query is the common case on every open, so don't delay it
            .debounce { if (it.isNullOrEmpty()) Duration.ZERO else 0.25.seconds }
            .map { searchQueryPredicate(it ?: "") },
        currentDownloads,
        getExtensions.subscribe(),
    ) { predicate, downloads, (_updates, _loaded, _available, _notLoaded) ->
        buildMap {
            val updates = _updates.filter(predicate).map(extensionMapper(downloads))
            if (updates.isNotEmpty()) {
                put(ExtensionUiModel.Header.Resource(MR.strings.ext_updates_pending), updates)
            }

            val notLoaded = _notLoaded.filter(predicate).map(extensionMapper(downloads))
            if (notLoaded.isNotEmpty()) {
                put(ExtensionUiModel.Header.Resource(MR.strings.ext_not_loaded), notLoaded)
            }

            val loaded = _loaded.filter(predicate).map(extensionMapper(downloads))
            if (loaded.isNotEmpty()) {
                put(ExtensionUiModel.Header.Resource(MR.strings.ext_installed), loaded)
            }

            // Group by display name, merging languages that share one instead of the later
            // group overwriting the earlier in the map
            val languagesWithExtensions = _available
                .filter(predicate)
                .groupBy { it.lang }
                .toSortedMap(LocaleHelper.comparator)
                .entries
                .groupBy(
                    keySelector = { (lang, _) -> LocaleHelper.getSourceDisplayName(lang, context) },
                    valueTransform = { (_, exts) -> exts },
                )
                .mapValues { (_, groups) -> groups.flatten().map(extensionMapper(downloads)) }
                .mapKeys { (displayName, _) -> ExtensionUiModel.Header.Text(displayName) }
            if (languagesWithExtensions.isNotEmpty()) {
                putAll(languagesWithExtensions)
            }
        }
    }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5.seconds), null)

    val state: StateFlow<State> = combine(
        items,
        searchQuery,
        isRefreshing,
        preferences.extensionUpdatesCount.changes(),
        basePreferences.extensionInstaller.changes(),
    ) { items, searchQuery, isRefreshing, updates, installer ->
        State(
            isLoading = items == null,
            isRefreshing = isRefreshing,
            items = items.orEmpty(),
            updates = updates,
            installer = installer,
            searchQuery = searchQuery,
        )
    }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5.seconds), State())

    init {
        viewModelScope.launch(Dispatchers.IO) { findAvailableExtensions() }
        viewModelScope.launch {
            getExtensions.subscribe().collect { (updates, loaded, available, notLoaded) ->
                allExtensions.update { updates + loaded + available + notLoaded }
            }
        }
    }

    fun searchQueryPredicate(query: String): (Extension) -> Boolean {
        val subqueries = query.split(",")
            .map { it.trim() }
            .filterNot { it.isBlank() }

        if (subqueries.isEmpty()) return { true }

        return { extension ->
            subqueries.any { subquery ->
                if (extension.name.contains(subquery, ignoreCase = true)) return@any true

                when (extension) {
                    is Extension.Loaded -> extension.sources.any { source ->
                        source.name.contains(subquery, ignoreCase = true) ||
                            (source as? HttpSource)?.let {
                                runCatching { it.getHomeUrl() }.getOrNull()
                            }?.contains(subquery, ignoreCase = true) == true ||
                            source.id == subquery.toLongOrNull()
                    }

                    is Extension.Available -> extension.sources.any {
                        it.name.contains(subquery, ignoreCase = true) ||
                            it.baseUrl.contains(subquery, ignoreCase = true) ||
                            it.id == subquery.toLongOrNull()
                    }

                    else -> false
                }
            }
        }
    }

    fun search(query: String?) {
        searchQuery.update { query }
    }

    fun updateAllExtensions() {
        // Medio 13: bulk acts on the whole set, not the search-filtered view.
        viewModelScope.launch(Dispatchers.IO) {
            // Bounded parallelism instead of one download per pending update at once
            val semaphore = Semaphore(MAX_PARALLEL_UPDATES)
            allExtensions.value
                .filterIsInstance<Extension.Installed>()
                .filter { it.hasUpdate }
                .distinctBy { it.pkgName }
                .forEach { extension ->
                    launch {
                        semaphore.withPermit { updateExtensionAndAwait(extension) }
                    }
                }
        }
    }

    fun installExtension(extension: Extension.Available) {
        if (!claimInstall(extension.pkgName)) return
        viewModelScope.launch(Dispatchers.IO) {
            try {
                extensionManager.installExtension(extension).collectToInstallUpdate(extension)
            } finally {
                releaseInstall(extension.pkgName)
            }
        }
    }

    fun updateExtension(extension: Extension.Installed) {
        viewModelScope.launch(Dispatchers.IO) { updateExtensionAndAwait(extension) }
    }

    private suspend fun updateExtensionAndAwait(extension: Extension.Installed) {
        if (!claimInstall(extension.pkgName)) return
        try {
            extensionManager.updateExtension(extension).collectToInstallUpdate(extension)
        } finally {
            releaseInstall(extension.pkgName)
        }
    }

    private fun claimInstall(pkgName: String): Boolean =
        synchronized(installsInFlight) { installsInFlight.add(pkgName) }

    private fun releaseInstall(pkgName: String) {
        synchronized(installsInFlight) { installsInFlight.remove(pkgName) }
    }

    fun cancelInstallUpdateExtension(extension: Extension) {
        extensionManager.cancelInstallUpdateExtension(extension)
        removeDownloadState(extension)
    }

    private fun addDownloadState(extension: Extension, installStep: InstallStep) {
        currentDownloads.update { it + Pair(extension.pkgName, installStep) }
    }

    private fun removeDownloadState(extension: Extension) {
        currentDownloads.update { it - extension.pkgName }
    }

    private suspend fun Flow<InstallStep>.collectToInstallUpdate(extension: Extension) {
        var failed = false
        this
            .onEach { installStep ->
                addDownloadState(extension, installStep)
                if (installStep == InstallStep.Error) failed = true
            }
            // Every terminal step ends the collect, releasing the claim: Error or Idle must
            // not leave it hanging on a StateFlow that never completes
            .takeWhile { installStep -> !installStep.isCompleted() }
            // Medio 13: an Error step stays visible instead of being
            // wiped by completion before the user can see it.
            .onCompletion { if (!failed) removeDownloadState(extension) }
            .collect()
    }

    fun uninstallExtension(extension: Extension.Installed) {
        extensionManager.uninstallExtension(extension)
    }

    fun findAvailableExtensions() {
        viewModelScope.launch(Dispatchers.IO) {
            isRefreshing.update { true }
            try {
                extensionManager.findAvailableExtensions()
                delay(1.seconds)
            } finally {
                isRefreshing.update { false }
            }
        }
    }

    fun trustExtension(extension: Extension.NotLoaded) {
        extensionManager.trust(extension)
    }

    fun trustAllUntrusted() {
        val untrusted = allExtensions.value
            .filterIsInstance<Extension.NotLoaded>()
            .filter { it.reason is Extension.NotLoaded.Reason.Untrusted }

        untrusted.forEach { extension ->
            extensionManager.trust(extension)
        }
    }

    @Immutable
    data class State(
        val isLoading: Boolean = true,
        val isRefreshing: Boolean = false,
        val items: ItemGroups = mutableMapOf(),
        val updates: Int = 0,
        val installer: BasePreferences.ExtensionInstaller? = null,
        val searchQuery: String? = null,
    ) {
        val isEmpty = items.isEmpty()
        val untrustedCount: Int
            get() = items.values.flatten()
                .map { it.extension }
                .filterIsInstance<Extension.NotLoaded>()
                .count { it.reason is Extension.NotLoaded.Reason.Untrusted }
    }
}

typealias ItemGroups = Map<ExtensionUiModel.Header, List<ExtensionUiModel.Item>>

object ExtensionUiModel {
    sealed interface Header {
        data class Resource(val textRes: StringResource) : Header
        data class Text(val text: String) : Header
    }

    data class Item(
        val extension: Extension,
        val installStep: InstallStep,
    )
}

private const val MAX_PARALLEL_UPDATES = 3

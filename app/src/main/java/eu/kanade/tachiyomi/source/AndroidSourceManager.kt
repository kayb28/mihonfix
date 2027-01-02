package eu.kanade.tachiyomi.source

import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import eu.kanade.tachiyomi.data.download.DownloadManager
import eu.kanade.tachiyomi.extension.ExtensionManager
import eu.kanade.tachiyomi.source.online.HttpSource
import fork.core.source.SourceIdCollisionPolicy
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import logcat.LogPriority
import mihon.core.metro.AppCoroutineScope
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.source.model.StubSource
import tachiyomi.domain.source.repository.StubSourceRepository
import tachiyomi.domain.source.service.SourceManager
import tachiyomi.source.local.LocalSource
import java.util.concurrent.ConcurrentHashMap

@Inject
@SingleIn(AppScope::class)
@ContributesBinding(AppScope::class)
class AndroidSourceManager(
    @AppCoroutineScope private val scope: CoroutineScope,
    private val extensionManager: ExtensionManager,
    private val sourceRepository: StubSourceRepository,
    private val localSource: LocalSource,
    private val downloadManager: Lazy<DownloadManager>,
) : SourceManager {

    /**
     * Null until the extensions have loaded, so that nothing observes the empty seed value.
     */
    private val sourcesMapFlow = MutableStateFlow<Map<Long, Source>?>(null)

    private val stubSourcesMap = ConcurrentHashMap<Long, StubSource>()

    private val stubRegistrationJobs = ConcurrentHashMap<Long, Pair<StubSource, Job>>()

    override val sources: Flow<List<Source>> = sourcesMapFlow
        .filterNotNull()
        .map { it.values.toList() }

    init {
        scope.launch {
            extensionManager.loadedExtensionsFlow
                .collectLatest { extensions ->
                    val mutableMap = ConcurrentHashMap<Long, Source>(
                        mapOf(LocalSource.ID to localSource),
                    )
                    // AUD20-#11: cross-extension id collisions resolve deterministically
                    // (first by package name, the stub map's criterion) and are logged,
                    // never a silent last-writer-wins overwrite.
                    val resolution = SourceIdCollisionPolicy.resolve(
                        extensions.flatMap { extension ->
                            extension.sources.map { source ->
                                SourceIdCollisionPolicy.Claim(
                                    sourceId = source.id,
                                    extensionPackage = extension.pkgName,
                                    sourceName = source.name,
                                    source = source,
                                )
                            }
                        },
                    )
                    resolution.collisions.forEach { collision ->
                        val winner = collision.winner
                        val shadowed = collision.shadowed.joinToString {
                            "${it.extensionPackage} (${it.sourceName})"
                        }
                        logcat(LogPriority.WARN) {
                            "Source id ${collision.sourceId} claimed by multiple extensions: " +
                                "${winner.extensionPackage} (${winner.sourceName}) wins; shadowed: $shadowed"
                        }
                    }
                    resolution.winners.forEach { claim ->
                        mutableMap[claim.sourceId] = claim.source
                        registerStubSource(StubSource.from(claim.source))
                    }
                    sourcesMapFlow.value = mutableMap
                }
        }

        scope.launch {
            sourceRepository.subscribeAll()
                .collectLatest { sources ->
                    val emittedIds = sources.mapTo(HashSet()) { it.id }
                    stubSourcesMap.keys.removeAll { it !in emittedIds }
                    sources.forEach {
                        stubSourcesMap[it.id] = it
                    }
                }
        }
    }

    /**
     * Awaits the extensions to have loaded before returning the sources.
     */
    private suspend fun sourcesMap(): Map<Long, Source> = sourcesMapFlow.filterNotNull().first()

    override suspend fun get(sourceKey: Long): Source? {
        return sourcesMap()[sourceKey]
    }

    override suspend fun getOrStub(sourceKey: Long): Source {
        sourcesMap()[sourceKey]?.let { return it }
        stubSourcesMap[sourceKey]?.let { return it }
        val stub = createStubSource(sourceKey)
        // The empty stub is a fallback for an unknown id, not data worth caching:
        // caching it would hide a source that appears later. Real stubs are
        // inserted with putIfAbsent, without holding a map lock across the
        // suspending createStubSource call above.
        if (stub.name.isNotEmpty() || stub.lang.isNotEmpty()) {
            stubSourcesMap.putIfAbsent(sourceKey, stub)
        }
        return stub
    }

    override suspend fun getAll(): List<Source> {
        return sourcesMap().values.toList()
    }

    override suspend fun getOnlineSources(): List<HttpSource> {
        return sourcesMap().values.filterIsInstance<HttpSource>()
    }

    override suspend fun getStubSources(): List<StubSource> {
        val onlineSourceIds = getOnlineSources().map { it.id }
        return stubSourcesMap.values.filterNot { it.id in onlineSourceIds }
    }

    private fun registerStubSource(source: StubSource) {
        synchronized(stubRegistrationJobs) {
            val existing = stubRegistrationJobs[source.id]
            if (existing != null && existing.second.isActive && existing.first == source) {
                return
            }
            existing?.second?.cancel()
            lateinit var job: Job
            job = scope.launch {
                try {
                    val dbSource = sourceRepository.getStubSource(source.id)
                    if (dbSource == source) return@launch
                    sourceRepository.upsertStubSource(source.id, source.lang, source.name)
                    if (dbSource != null) {
                        downloadManager.value.renameSource(dbSource, source)
                    }
                } finally {
                    synchronized(stubRegistrationJobs) {
                        if (stubRegistrationJobs[source.id]?.second == job) {
                            stubRegistrationJobs.remove(source.id)
                        }
                    }
                }
            }
            stubRegistrationJobs[source.id] = source to job
        }
    }

    private suspend fun createStubSource(id: Long): StubSource {
        sourceRepository.getStubSource(id)?.let {
            return it
        }
        extensionManager.getSourceData(id)?.let {
            registerStubSource(it)
            return it
        }
        return StubSource(id = id, lang = "", name = "")
    }
}

package mihon.app.di

import android.app.Application
import android.content.Context
import androidx.lifecycle.ViewModel
import dev.zacsweers.metrox.viewmodel.ManualViewModelAssistedFactory
import dev.zacsweers.metrox.viewmodel.MetroViewModelFactory
import dev.zacsweers.metrox.viewmodel.ViewModelAssistedFactory
import dev.zacsweers.metrox.viewmodel.ViewModelGraph
import eu.kanade.domain.base.BasePreferences
import eu.kanade.domain.extension.interactor.TrustExtension
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.domain.track.interactor.AddTracks
import eu.kanade.domain.track.service.DelayedTrackingUpdateWorker
import eu.kanade.domain.track.service.TrackPreferences
import eu.kanade.domain.ui.UiPreferences
import eu.kanade.tachiyomi.App
import eu.kanade.tachiyomi.core.security.PrivacyPreferences
import eu.kanade.tachiyomi.core.security.SecurityPreferences
import eu.kanade.tachiyomi.data.backup.create.BackupCreateWorker
import eu.kanade.tachiyomi.data.backup.restore.BackupRestoreWorker
import eu.kanade.tachiyomi.data.cache.CoverCache
import eu.kanade.tachiyomi.data.download.DownloadCache
import eu.kanade.tachiyomi.data.download.DownloadManager
import eu.kanade.tachiyomi.data.download.DownloadWorker
import eu.kanade.tachiyomi.data.library.LibraryUpdateWorker
import eu.kanade.tachiyomi.data.library.MetadataUpdateWorker
import eu.kanade.tachiyomi.data.notification.NotificationReceiver
import eu.kanade.tachiyomi.data.track.TrackerManager
import eu.kanade.tachiyomi.data.track.TrackersRefreshWorker
import eu.kanade.tachiyomi.data.updater.AppUpdateChecker
import eu.kanade.tachiyomi.extension.ExtensionManager
import eu.kanade.tachiyomi.extension.util.ExtensionInstallActivity
import eu.kanade.tachiyomi.network.JavaScriptEngine
import eu.kanade.tachiyomi.network.NetworkHelper
import eu.kanade.tachiyomi.network.NetworkPreferences
import eu.kanade.tachiyomi.ui.base.delegate.SecureActivityDelegateImpl
import eu.kanade.tachiyomi.ui.main.MainActivity
import eu.kanade.tachiyomi.ui.reader.ReaderActivity
import eu.kanade.tachiyomi.ui.reader.setting.ReaderPreferences
import eu.kanade.tachiyomi.ui.setting.track.BaseOAuthLoginActivity
import eu.kanade.tachiyomi.ui.webview.WebViewActivity
import eu.kanade.tachiyomi.util.CrashLogUtil
import kotlinx.serialization.json.Json
import kotlinx.serialization.protobuf.ProtoBuf
import mihon.data.cache.ChapterCache
import mihon.domain.extension.interactor.GetExtensionStoreCountAsFlow
import mihon.domain.extension.repository.ExtensionStoreRepository
import nl.adaptivity.xmlutil.serialization.XML
import tachiyomi.core.common.preference.InMemoryPreferenceStore
import tachiyomi.core.common.preference.PreferenceStore
import tachiyomi.domain.backup.service.BackupPreferences
import tachiyomi.domain.category.interactor.GetCategories
import tachiyomi.domain.category.interactor.ResetCategoryFlags
import tachiyomi.domain.download.service.DownloadPreferences
import tachiyomi.domain.library.service.LibraryPreferences
import tachiyomi.domain.manga.interactor.GetFavorites
import tachiyomi.domain.manga.interactor.ResetViewerFlags
import tachiyomi.domain.source.service.SourceManager
import tachiyomi.domain.storage.service.StoragePreferences
import tachiyomi.domain.track.interactor.UpsertTrack
import tachiyomi.presentation.widget.BaseUpdatesGridGlanceWidget
import kotlin.reflect.KClass

/**
 * Reduced [AppGraph] for tests that only need the preference-backed corners of the graph.
 *
 * [readerPreferences] and [uiPreferences] are the REAL classes, both built over one shared
 * [InMemoryPreferenceStore], so a test sees the production defaults (reader theme black,
 * theme mode system, …) and can move them through the same [tachiyomi.core.common.preference.Preference]
 * API the app uses. That pair is what the reader theme plumbing reads:
 * `Context.createReaderThemeContext()` (theme mode + reader theme) and
 * `ReaderTextPageView` (reader theme for its contrast safety net).
 *
 * [readerPreferences] and [uiPreferences] share a single [preferenceStore] on purpose,
 * mirroring production. A new instance gets a clean store unless one is injected.
 * Each key returns the same shared instance registered in the store, so set/delete
 * are visible across reads; pre-seed via initialPreferences or by setting a value
 * on the preference obtained from the store.
 *
 * [context] returns the real applicationContext when one is supplied. Everything else —
 * every other property and every `inject(...)`, including the members inherited from
 * `ViewModelGraph` — throws [TestGraphAccessError] naming the member: a test that reaches
 * for more of the graph must say so explicitly instead of silently getting a fake.
 */
class TestAppGraph(
    context: Context? = null,
    internal val preferenceStore: PreferenceStore = InMemoryPreferenceStore(),
) : AppGraph,
    ViewModelGraph by ThrowingViewModelGraph {

    private val appContext: Application? = context?.applicationContext as? Application

    init {
        // A supplied context that is not an Application must fail loudly here,
        // not degrade to the same null as "no context supplied".
        require(context == null || appContext != null) {
            "TestAppGraph needs an Application context, got ${context?.applicationContext}"
        }
    }

    override val readerPreferences: ReaderPreferences by lazy {
        ReaderPreferences(preferenceStore)
    }

    override val uiPreferences: UiPreferences by lazy {
        UiPreferences(preferenceStore)
    }

    override fun inject(app: App): Unit = notAvailable("inject(App)")

    override fun inject(mainActivity: MainActivity): Unit = notAvailable("inject(MainActivity)")

    override fun inject(readerActivity: ReaderActivity): Unit = notAvailable("inject(ReaderActivity)")

    override fun inject(webViewActivity: WebViewActivity): Unit = notAvailable("inject(WebViewActivity)")

    override fun inject(baseOAuthLoginActivity: BaseOAuthLoginActivity): Unit =
        notAvailable("inject(BaseOAuthLoginActivity)")

    override fun inject(libraryUpdateWorker: LibraryUpdateWorker): Unit = notAvailable("inject(LibraryUpdateWorker)")

    override fun inject(metadataUpdateWorker: MetadataUpdateWorker): Unit = notAvailable("inject(MetadataUpdateWorker)")

    override fun inject(trackersRefreshWorker: TrackersRefreshWorker): Unit =
        notAvailable("inject(TrackersRefreshWorker)")

    override fun inject(backupRestoreWorker: BackupRestoreWorker): Unit = notAvailable("inject(BackupRestoreWorker)")

    override fun inject(backupCreateWorker: BackupCreateWorker): Unit = notAvailable("inject(BackupCreateWorker)")

    override fun inject(delayedTrackingUpdateWorker: DelayedTrackingUpdateWorker): Unit =
        notAvailable("inject(DelayedTrackingUpdateWorker)")

    override fun inject(downloadWorker: DownloadWorker): Unit = notAvailable("inject(DownloadWorker)")

    override fun inject(notificationReceiver: NotificationReceiver): Unit = notAvailable("inject(NotificationReceiver)")

    override fun inject(notificationReceiver: SecureActivityDelegateImpl): Unit =
        notAvailable("inject(SecureActivityDelegateImpl)")

    override fun inject(extensionInstallActivity: ExtensionInstallActivity): Unit = notAvailable(
        "inject(ExtensionInstallActivity)",
    )

    override fun inject(widget: BaseUpdatesGridGlanceWidget): Unit =
        notAvailable("inject(BaseUpdatesGridGlanceWidget)")

    override val context: Application
        get() = appContext ?: notAvailable("context")

    override val viewModelFactory: MetroViewModelFactory get() = notAvailable("viewModelFactory")

    override val basePreferences: BasePreferences get() = notAvailable("basePreferences")

    override val networkPreferences: NetworkPreferences get() = notAvailable("networkPreferences")

    override val libraryPreferences: LibraryPreferences get() = notAvailable("libraryPreferences")

    override val sourcePreferences: SourcePreferences get() = notAvailable("sourcePreferences")

    override val trackPreferences: TrackPreferences get() = notAvailable("trackPreferences")

    override val backupPreferences: BackupPreferences get() = notAvailable("backupPreferences")

    override val storagePreferences: StoragePreferences get() = notAvailable("storagePreferences")

    override val privacyPreferences: PrivacyPreferences get() = notAvailable("privacyPreferences")

    override val securityPreferences: SecurityPreferences get() = notAvailable("securityPreferences")

    override val downloadPreferences: DownloadPreferences get() = notAvailable("downloadPreferences")

    override val crashLogUtil: CrashLogUtil get() = notAvailable("crashLogUtil")

    override val downloadManager: DownloadManager get() = notAvailable("downloadManager")

    override val updateChecker: AppUpdateChecker get() = notAvailable("updateChecker")

    override val trustExtension: TrustExtension get() = notAvailable("trustExtension")

    override val extensionStoreRepository: ExtensionStoreRepository get() = notAvailable("extensionStoreRepository")

    override val sourceManager: SourceManager get() = notAvailable("sourceManager")

    override val trackerManager: TrackerManager get() = notAvailable("trackerManager")

    override val extensionManager: ExtensionManager get() = notAvailable("extensionManager")

    override val chapterCache: ChapterCache get() = notAvailable("chapterCache")

    override val coverCache: CoverCache get() = notAvailable("coverCache")

    override val downloadCache: DownloadCache get() = notAvailable("downloadCache")

    override val json: Json get() = notAvailable("json")

    override val protoBuf: ProtoBuf get() = notAvailable("protoBuf")

    override val xml: XML get() = notAvailable("xml")

    override val networkHelper: NetworkHelper get() = notAvailable("networkHelper")

    override val javaScriptEngine: JavaScriptEngine get() = notAvailable("javaScriptEngine")

    override val getFavorites: GetFavorites get() = notAvailable("getFavorites")

    override val getCategories: GetCategories get() = notAvailable("getCategories")

    override val resetViewerFlags: ResetViewerFlags get() = notAvailable("resetViewerFlags")

    override val resetCategoryFlags: ResetCategoryFlags get() = notAvailable("resetCategoryFlags")

    override val addTracks: AddTracks get() = notAvailable("addTracks")

    override val upsertTrack: UpsertTrack get() = notAvailable("upsertTrack")

    override val getExtensionStoreCountAsFlow: GetExtensionStoreCountAsFlow
        get() = notAvailable("getExtensionStoreCountAsFlow")
}

/**
 * Thrown when test code touches an [AppGraph] member that [TestAppGraph]
 * does not provide.
 *
 * Extends [AssertionError] on purpose: production `catch (Exception)` blocks
 * must not swallow it and turn a missing test binding into a fake
 * network/decode failure that lets the test pass without exercising anything.
 */
class TestGraphAccessError(
    val member: String,
) : AssertionError(
    "TestAppGraph.$member is not available in tests. Only readerPreferences " +
        "and uiPreferences are provided, plus context when TestAppGraph is " +
        "created with one. Add a real binding in TestAppGraph instead of " +
        "mounting an ad-hoc graph in the test.",
)

private fun notAvailable(member: String): Nothing = throw TestGraphAccessError(member)

/**
 * The four [ViewModelGraph] members, isolated in one place.
 *
 * Copied from metrox-viewmodel 1.6.1 because [AppGraph] extends
 * [ViewModelGraph] and a hand-written implementation must satisfy the whole
 * interface. When metrox-viewmodel is updated and this stops compiling, the
 * fix is here and only here: add or rename the member to match the new
 * interface, keeping the named [TestGraphAccessError]. The compile failure
 * is the detector; do not silence it with mocks.
 */
private object ThrowingViewModelGraph : ViewModelGraph {

    override val viewModelProviders: Map<KClass<out ViewModel>, () -> ViewModel>
        get() = notAvailable("viewModelProviders")

    override val assistedFactoryProviders: Map<KClass<out ViewModel>, () -> ViewModelAssistedFactory>
        get() = notAvailable("assistedFactoryProviders")

    override val manualAssistedFactoryProviders:
        Map<KClass<out ManualViewModelAssistedFactory>, () -> ManualViewModelAssistedFactory>
        get() = notAvailable("manualAssistedFactoryProviders")

    override val metroViewModelFactory: MetroViewModelFactory
        get() = notAvailable("metroViewModelFactory")
}

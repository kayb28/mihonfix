package mihon.app.di

import android.content.Context
import androidx.lifecycle.ViewModel
import dev.zacsweers.metrox.viewmodel.ManualViewModelAssistedFactory
import dev.zacsweers.metrox.viewmodel.MetroViewModelFactory
import dev.zacsweers.metrox.viewmodel.ViewModelAssistedFactory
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
 * Everything else — every other property and every `inject(...)`, including the members
 * inherited from `ViewModelGraph` — throws [UnsupportedOperationException]: a test that
 * reaches for more of the graph must say so explicitly instead of silently getting a fake.
 */
class TestAppGraph : AppGraph {

    private val preferenceStore = InMemoryPreferenceStore()

    override val readerPreferences: ReaderPreferences = ReaderPreferences(preferenceStore)

    override val uiPreferences: UiPreferences = UiPreferences(preferenceStore)

    override fun inject(app: App): Unit = notAvailable()

    override fun inject(mainActivity: MainActivity): Unit = notAvailable()

    override fun inject(readerActivity: ReaderActivity): Unit = notAvailable()

    override fun inject(webViewActivity: WebViewActivity): Unit = notAvailable()

    override fun inject(baseOAuthLoginActivity: BaseOAuthLoginActivity): Unit = notAvailable()

    override fun inject(libraryUpdateWorker: LibraryUpdateWorker): Unit = notAvailable()

    override fun inject(metadataUpdateWorker: MetadataUpdateWorker): Unit = notAvailable()

    override fun inject(trackersRefreshWorker: TrackersRefreshWorker): Unit = notAvailable()

    override fun inject(backupRestoreWorker: BackupRestoreWorker): Unit = notAvailable()

    override fun inject(backupCreateWorker: BackupCreateWorker): Unit = notAvailable()

    override fun inject(delayedTrackingUpdateWorker: DelayedTrackingUpdateWorker): Unit = notAvailable()

    override fun inject(downloadWorker: DownloadWorker): Unit = notAvailable()

    override fun inject(notificationReceiver: NotificationReceiver): Unit = notAvailable()

    override fun inject(notificationReceiver: SecureActivityDelegateImpl): Unit = notAvailable()

    override fun inject(extensionInstallActivity: ExtensionInstallActivity): Unit = notAvailable()

    override fun inject(widget: BaseUpdatesGridGlanceWidget): Unit = notAvailable()

    override val context: Context get() = notAvailable()

    override val viewModelFactory: MetroViewModelFactory get() = notAvailable()

    override val basePreferences: BasePreferences get() = notAvailable()

    override val networkPreferences: NetworkPreferences get() = notAvailable()

    override val libraryPreferences: LibraryPreferences get() = notAvailable()

    override val sourcePreferences: SourcePreferences get() = notAvailable()

    override val trackPreferences: TrackPreferences get() = notAvailable()

    override val backupPreferences: BackupPreferences get() = notAvailable()

    override val storagePreferences: StoragePreferences get() = notAvailable()

    override val privacyPreferences: PrivacyPreferences get() = notAvailable()

    override val securityPreferences: SecurityPreferences get() = notAvailable()

    override val downloadPreferences: DownloadPreferences get() = notAvailable()

    override val crashLogUtil: CrashLogUtil get() = notAvailable()

    override val downloadManager: DownloadManager get() = notAvailable()

    override val updateChecker: AppUpdateChecker get() = notAvailable()

    override val trustExtension: TrustExtension get() = notAvailable()

    override val extensionStoreRepository: ExtensionStoreRepository get() = notAvailable()

    override val sourceManager: SourceManager get() = notAvailable()

    override val trackerManager: TrackerManager get() = notAvailable()

    override val extensionManager: ExtensionManager get() = notAvailable()

    override val chapterCache: ChapterCache get() = notAvailable()

    override val coverCache: CoverCache get() = notAvailable()

    override val downloadCache: DownloadCache get() = notAvailable()

    override val json: Json get() = notAvailable()

    override val protoBuf: ProtoBuf get() = notAvailable()

    override val xml: XML get() = notAvailable()

    override val networkHelper: NetworkHelper get() = notAvailable()

    override val javaScriptEngine: JavaScriptEngine get() = notAvailable()

    override val getFavorites: GetFavorites get() = notAvailable()

    override val getCategories: GetCategories get() = notAvailable()

    override val resetViewerFlags: ResetViewerFlags get() = notAvailable()

    override val resetCategoryFlags: ResetCategoryFlags get() = notAvailable()

    override val addTracks: AddTracks get() = notAvailable()

    override val upsertTrack: UpsertTrack get() = notAvailable()

    override val getExtensionStoreCountAsFlow: GetExtensionStoreCountAsFlow get() = notAvailable()

    // Members inherited from ViewModelGraph (metrox-viewmodel 1.6.1, read from the
    // artifact's sources jar: ViewModelGraph.kt + MetroViewModelMultibindings).

    override val viewModelProviders: Map<KClass<out ViewModel>, () -> ViewModel> get() = notAvailable()

    override val assistedFactoryProviders: Map<KClass<out ViewModel>, () -> ViewModelAssistedFactory>
        get() = notAvailable()

    override val manualAssistedFactoryProviders:
        Map<KClass<out ManualViewModelAssistedFactory>, () -> ManualViewModelAssistedFactory>
        get() = notAvailable()

    override val metroViewModelFactory: MetroViewModelFactory get() = notAvailable()

    private fun notAvailable(): Nothing = throw UnsupportedOperationException(
        "TestAppGraph only provides readerPreferences and uiPreferences; " +
            "the rest of AppGraph is not available in tests.",
    )
}

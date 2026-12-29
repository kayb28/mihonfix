package eu.kanade.tachiyomi.extension.util

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import androidx.core.content.ContextCompat
import androidx.core.content.pm.PackageInfoCompat
import androidx.core.net.toUri
import dev.zacsweers.metro.Inject
import eu.kanade.domain.base.BasePreferences
import eu.kanade.tachiyomi.extension.installer.Installer
import eu.kanade.tachiyomi.extension.model.Extension
import eu.kanade.tachiyomi.extension.model.InstallStep
import eu.kanade.tachiyomi.network.NetworkHelper
import eu.kanade.tachiyomi.network.await
import eu.kanade.tachiyomi.util.storage.getUriCompat
import eu.kanade.tachiyomi.util.system.isPackageInstalled
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import logcat.LogPriority
import mihon.core.metro.AppCoroutineScope
import okhttp3.OkHttpClient
import okhttp3.Request
import tachiyomi.core.common.util.system.logcat
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * The installer which installs, updates and uninstalls the extensions.
 *
 * @param context The application context.
 */
@Inject
class ExtensionInstaller(
    @AppCoroutineScope private val scope: CoroutineScope,
    private val context: Context,
    basePreferences: BasePreferences,
    networkHelper: NetworkHelper,
) {

    private val activeJobs = ConcurrentHashMap<String, Job>()
    private val activeSteps = ConcurrentHashMap<Long, MutableStateFlow<InstallStep>>()
    private val activeDownloads = ConcurrentHashMap<String, Long>()
    private val extensionInstaller = basePreferences.extensionInstaller

    private val httpClient: OkHttpClient by lazy { networkHelper.client }

    /**
     * Adds the given extension to the downloads queue and returns an observable containing its
     * step in the installation process.
     *
     * @param extension The listing to install, whose apk must be signed with its store's key.
     * @param isUpdateForPrivatelyInstalled If this is an update for a privately installed extension
     */
    fun downloadAndInstall(
        extension: Extension.Available,
        isUpdateForPrivatelyInstalled: Boolean = false,
    ): Flow<InstallStep> {
        // Unique per attempt: a package-name hash collides across packages, can be the -1
        // sentinel, and ties a retry to the previous attempt's step and file
        val downloadId = nextDownloadId()
        cancelInstall(extension.pkgName)

        val step = MutableStateFlow<InstallStep>(InstallStep.Pending)
        activeSteps[downloadId] = step
        activeDownloads[extension.pkgName] = downloadId

        val job = scope.launch {
            val tmpFile = File(context.cacheDir, "extension_$downloadId.apk")
            try {
                step.value = InstallStep.Downloading
                require(extension.apkUrl.startsWith("https://", ignoreCase = true)) {
                    "Extension apk url is not https"
                }
                val request = Request.Builder().url(extension.apkUrl).build()
                httpClient.newCall(request).await().use { response ->
                    if (!response.isSuccessful) {
                        throw Exception("Failed to download extension")
                    }
                    if (response.body.contentLength() > MAX_APK_BYTES) {
                        throw Exception("Extension apk is too large")
                    }
                    // Interruptible so cancelInstall stops the body read too, and bounded so a
                    // hostile or broken server can't fill the cache
                    runInterruptible {
                        response.body.byteStream().use { input ->
                            tmpFile.outputStream().use { output ->
                                val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                                var total = 0L
                                while (true) {
                                    val read = input.read(buffer)
                                    if (read == -1) break
                                    total += read
                                    if (total > MAX_APK_BYTES) {
                                        throw Exception("Extension apk is too large")
                                    }
                                    output.write(buffer, 0, read)
                                }
                            }
                        }
                    }
                }

                // The download must be the listing the user picked, signed with the store's
                // pinned key as a current signer: same package, same version, an extension,
                // the advertised lib, and no content warning above the advertised one
                val packageInfo = ExtensionLoader.getArchivePackageInfo(context, tmpFile)
                val signatures = packageInfo?.let { ExtensionLoader.getSignatures(it) }.orEmpty()
                val libVersion = packageInfo?.let { ExtensionLoader.libVersionOf(it) }
                val matchesListing = packageInfo != null &&
                    packageInfo.packageName == extension.pkgName &&
                    PackageInfoCompat.getLongVersionCode(packageInfo) == extension.versionCode &&
                    ExtensionLoader.isPackageAnExtension(packageInfo) &&
                    libVersion != null &&
                    kotlin.math.abs(libVersion - extension.libVersion) < LIB_VERSION_EPSILON &&
                    ExtensionLoader.contentWarningOf(packageInfo).ordinal <= extension.contentWarning.ordinal &&
                    extension.store.signingKey in signatures
                if (!matchesListing) {
                    tmpFile.delete()
                    throw Exception(
                        "Downloaded apk does not match the listing of ${extension.pkgName} " +
                            "from ${extension.store.name}",
                    )
                }

                ensureActive()
                step.value = InstallStep.Installing
                installApk(downloadId, tmpFile, packageInfo, extension, isUpdateForPrivatelyInstalled)
            } catch (e: Exception) {
                tmpFile.delete()
                if (e is CancellationException) throw e
                logcat(LogPriority.INFO, e)
                step.value = InstallStep.Error
            }
        }

        activeJobs[extension.pkgName] = job
        job.invokeOnCompletion {
            // Only this attempt's entries: a retry may already have replaced them
            activeJobs.remove(extension.pkgName, job)
        }

        return step.asStateFlow()
            .onCompletion {
                activeJobs.remove(extension.pkgName, job)
                activeSteps.remove(downloadId, step)
                activeDownloads.remove(extension.pkgName, downloadId)
                if (!step.value.isCompleted()) {
                    Installer.cancelInstallQueue(downloadId)
                }
                job.cancel()
            }
    }

    /**
     * Starts an intent to install the extension at the given uri.
     *
     * @param tempFile The file of the extension to install. Delete after use.
     * @param packageInfo The package info already read from [tempFile].
     * @param isUpdateForPrivatelyInstalled If this install is an update for a privately installed extension
     */
    private fun installApk(
        downloadId: Long,
        tempFile: File,
        packageInfo: PackageInfo,
        extension: Extension.Available,
        isUpdateForPrivatelyInstalled: Boolean = false,
    ) {
        if (isUpdateForPrivatelyInstalled) {
            installApkPrivately(downloadId, tempFile, packageInfo)
            return
        }

        when (val installer = extensionInstaller.get()) {
            BasePreferences.ExtensionInstaller.LEGACY -> {
                val intent = Intent(context, ExtensionInstallActivity::class.java)
                    .setDataAndType(tempFile.getUriCompat(context), APK_MIME)
                    .putExtra(EXTRA_DOWNLOAD_ID, downloadId)
                    .putExtra(EXTRA_PKG_NAME, extension.pkgName)
                    .putExtra(EXTRA_VERSION_CODE, extension.versionCode)
                    .setFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)

                context.startActivity(intent)
            }

            BasePreferences.ExtensionInstaller.PRIVATE -> {
                installApkPrivately(downloadId, tempFile, packageInfo)
            }

            else -> {
                val intent = ExtensionInstallService.getIntent(
                    context,
                    downloadId,
                    tempFile.getUriCompat(context),
                    installer,
                    extension.pkgName,
                )
                ContextCompat.startForegroundService(context, intent)
            }
        }
    }

    private fun installApkPrivately(downloadId: Long, tempFile: File, packageInfo: PackageInfo) {
        try {
            ExtensionLoader.installPrivateExtensionFile(context, tempFile, packageInfo)
            updateInstallStep(downloadId, InstallStep.Installed)
        } catch (e: Exception) {
            logcat(LogPriority.INFO, e) { "Failed to install extension privately" }
            updateInstallStep(downloadId, InstallStep.Error)
        }

        tempFile.delete()
    }

    /**
     * Cancels extension install and remove from download manager and installer.
     */
    fun cancelInstall(pkgName: String) {
        activeJobs.remove(pkgName)?.cancel()
        val downloadId = activeDownloads.remove(pkgName) ?: return
        Installer.cancelInstallQueue(downloadId)
        activeSteps.remove(downloadId)?.value = InstallStep.Idle
    }

    /**
     * Starts an intent to uninstall the extension by the given package name.
     *
     * @param pkgName The package name of the extension to uninstall
     */
    fun uninstallApk(pkgName: String) {
        if (context.isPackageInstalled(pkgName)) {
            @Suppress("DEPRECATION")
            val intent = Intent(Intent.ACTION_UNINSTALL_PACKAGE, "package:$pkgName".toUri())
                .setFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        } else if (ExtensionLoader.uninstallPrivateExtension(context, pkgName)) {
            ExtensionInstallReceiver.notifyRemoved(context, pkgName)
        } else {
            logcat(LogPriority.ERROR) { "Could not delete the private copy of $pkgName" }
        }
    }

    /**
     * Sets the step of the installation of an extension.
     *
     * @param downloadId The id of the download.
     * @param step New install step.
     */
    fun updateInstallStep(downloadId: Long, step: InstallStep) {
        val flow = activeSteps[downloadId] ?: return
        flow.value = step
        if (step.isCompleted()) {
            // Collectors already hold the flow, so dropping the map entry loses nothing and
            // keeps finished attempts from accumulating
            activeSteps.remove(downloadId, flow)
            activeDownloads.entries.removeIf { it.value == downloadId }
        }
    }

    companion object {
        const val APK_MIME = "application/vnd.android.package-archive"
        const val EXTRA_DOWNLOAD_ID = "ExtensionInstaller.extra.DOWNLOAD_ID"
        const val EXTRA_PKG_NAME = "ExtensionInstaller.extra.PKG_NAME"
        const val EXTRA_VERSION_CODE = "ExtensionInstaller.extra.VERSION_CODE"

        private val downloadIdCounter = AtomicLong(System.currentTimeMillis())

        private fun nextDownloadId(): Long = downloadIdCounter.incrementAndGet()
    }
}

private const val MAX_APK_BYTES = 200L * 1024 * 1024
private const val LIB_VERSION_EPSILON = 0.001

package eu.kanade.tachiyomi.extension.util

import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.core.content.pm.PackageInfoCompat
import dev.zacsweers.metro.Inject
import eu.kanade.tachiyomi.extension.ExtensionManager
import eu.kanade.tachiyomi.extension.model.InstallStep
import eu.kanade.tachiyomi.util.system.hasMiuiPackageInstaller
import eu.kanade.tachiyomi.util.system.toast
import logcat.LogPriority
import mihon.app.di.appGraph
import tachiyomi.core.common.util.system.logcat
import kotlin.time.Duration.Companion.seconds

/**
 * Activity used to install extensions, because we can only receive the result of the installation
 * with [startActivityForResult], which we need to update the UI.
 */
class ExtensionInstallActivity : Activity() {

    @Inject private lateinit var extensionManager: ExtensionManager

    // MIUI package installer bug workaround
    private var ignoreUntil = 0L
    private var ignoreResult = false
    private var hasIgnoredResult = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        appGraph.inject(this)

        // Recreated (rotation, process death) while the system installer is open: its result is
        // redelivered to this instance, so launching it again would stack a second install
        if (savedInstanceState != null) return

        @Suppress("DEPRECATION")
        val installIntent = Intent(Intent.ACTION_INSTALL_PACKAGE)
            .setDataAndType(intent.data, intent.type)
            .putExtra(Intent.EXTRA_RETURN_RESULT, true)
            .setFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)

        if (hasMiuiPackageInstaller) {
            ignoreResult = true
            ignoreUntil = System.nanoTime() + 1.seconds.inWholeNanoseconds
        }

        try {
            startActivityForResult(installIntent, INSTALL_REQUEST_CODE)
        } catch (error: Exception) {
            // Either install package can't be found (probably bots) or there's a security exception
            // with the download manager. Nothing we can workaround.
            toast(error.message)
            reportStep(InstallStep.Error)
            finish()
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (ignoreResult && System.nanoTime() < ignoreUntil) {
            hasIgnoredResult = true
            return
        }
        if (requestCode == INSTALL_REQUEST_CODE) {
            checkInstallationResult(resultCode)
        }
        finish()
    }

    override fun onStart() {
        super.onStart()
        if (hasIgnoredResult) {
            checkInstallationResult(RESULT_CANCELED)
            finish()
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        // Only once finished: on a configuration change the system installer may still be
        // reading the apk through this uri
        if (isFinishing) {
            intent.data?.let { runCatching { contentResolver.delete(it, null, null) } }
        }
    }

    private fun checkInstallationResult(resultCode: Int) {
        val newStep = when (resultCode) {
            // RESULT_OK alone doesn't say the picked package/version is what landed
            RESULT_OK -> if (isExpectedPackageInstalled()) InstallStep.Installed else InstallStep.Error
            RESULT_CANCELED -> InstallStep.Idle
            else -> {
                logcat(LogPriority.INFO) { "The installer reported a failure ($resultCode)" }
                InstallStep.Error
            }
        }
        reportStep(newStep)
    }

    private fun isExpectedPackageInstalled(): Boolean {
        val pkgName = intent.getStringExtra(ExtensionInstaller.EXTRA_PKG_NAME) ?: return false
        val versionCode = intent.getLongExtra(ExtensionInstaller.EXTRA_VERSION_CODE, -1L)
        return try {
            val installed = packageManager.getPackageInfo(pkgName, 0)
            versionCode == -1L || PackageInfoCompat.getLongVersionCode(installed) == versionCode
        } catch (_: PackageManager.NameNotFoundException) {
            false
        }
    }

    private fun reportStep(step: InstallStep) {
        val downloadId = intent.getLongExtra(ExtensionInstaller.EXTRA_DOWNLOAD_ID, -1L)
        if (downloadId != -1L) {
            extensionManager.updateInstallStep(downloadId, step)
        }
    }
}

private const val INSTALL_REQUEST_CODE = 500

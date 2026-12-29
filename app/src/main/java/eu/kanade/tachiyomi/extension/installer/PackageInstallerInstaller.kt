package eu.kanade.tachiyomi.extension.installer

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.app.Service
import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageInstaller
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.core.content.IntentSanitizer
import eu.kanade.tachiyomi.extension.model.InstallStep
import eu.kanade.tachiyomi.util.lang.use
import eu.kanade.tachiyomi.util.system.getParcelableExtraCompat
import eu.kanade.tachiyomi.util.system.getUriSize
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import logcat.LogPriority
import tachiyomi.core.common.util.system.logcat

class PackageInstallerInstaller(private val service: Service) : Installer(service) {

    private val packageInstaller = service.packageManager.packageInstaller

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val packageActionReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            // A result is only ours if it names the session of the entry still being processed;
            // a late broadcast for a cancelled session must not complete the next install
            val session = activeSession ?: return
            val (entry, sessionId) = session
            val resultSessionId = intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1)
            if (resultSessionId != -1 && resultSessionId != sessionId) return
            if (getActiveEntry() != entry) return

            val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
            when (status) {
                PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                    val userAction = intent.getParcelableExtraCompat<Intent>(Intent.EXTRA_INTENT)
                        ?.takeIf { it.action != null }
                        ?.run {
                            // Doesn't actually needed as the receiver is actually not exported
                            // But the warnings can't be suppressed without this
                            IntentSanitizer.Builder()
                                .allowAction(this.action!!)
                                .allowExtra(PackageInstaller.EXTRA_SESSION_ID) { id -> id == sessionId }
                                .allowAnyComponent()
                                .allowPackage {
                                    // There is no way to check the actual installer name so allow all.
                                    true
                                }
                                .build()
                                .sanitizeByFiltering(this)
                        }
                    if (userAction == null) {
                        logcat(LogPriority.INFO) {
                            "The system installer asked for an action it didn't provide: $intent"
                        }
                        abandonSession(sessionId)
                        continueQueue(entry, InstallStep.Error)
                        return
                    }
                    userAction.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    try {
                        service.startActivity(userAction)
                    } catch (e: ActivityNotFoundException) {
                        // Some devices have the system installer's confirmation screen disabled or removed
                        logcat(LogPriority.WARN, e) { "Nothing can confirm the install" }
                        abandonSession(sessionId)
                        continueQueue(entry, InstallStep.Error)
                    }
                }
                PackageInstaller.STATUS_FAILURE_ABORTED -> {
                    activeSession = null
                    continueQueue(entry, InstallStep.Idle)
                }
                PackageInstaller.STATUS_SUCCESS -> {
                    activeSession = null
                    continueQueue(entry, InstallStep.Installed)
                }
                else -> {
                    logcat(LogPriority.INFO) {
                        "The system installer failed ($status): ${intent.getStringExtra(
                            PackageInstaller.EXTRA_STATUS_MESSAGE,
                        )}"
                    }
                    activeSession = null
                    continueQueue(entry, InstallStep.Error)
                }
            }
        }
    }

    @Volatile
    private var activeSession: Pair<Entry, Int>? = null

    // Always ready
    override var ready = true

    override fun processEntry(entry: Entry) {
        super.processEntry(entry)
        activeSession = null
        scope.launch {
            var sessionId: Int? = null
            try {
                // Cancelled before the session exists: the queue already moved on, so this
                // coroutine must not create a session whose result would land on the next entry
                if (getActiveEntry() != entry) return@launch
                val fileSize = service.getUriSize(entry.uri) ?: throw IllegalStateException()
                val installParams = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    installParams.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
                }
                installParams.setSize(fileSize)
                val createdSessionId = packageInstaller.createSession(installParams)
                sessionId = createdSessionId
                activeSession = entry to createdSessionId
                if (getActiveEntry() != entry) {
                    abandonSession(createdSessionId)
                    return@launch
                }

                val inputStream = service.contentResolver.openInputStream(entry.uri) ?: throw IllegalStateException()
                val session = packageInstaller.openSession(createdSessionId)
                val outputStream = session.openWrite(entry.downloadId.toString(), 0, fileSize)
                session.use {
                    arrayOf(inputStream, outputStream).use {
                        inputStream.copyTo(outputStream)
                        session.fsync(outputStream)
                    }
                    service.contentResolver.delete(entry.uri, null, null)

                    if (getActiveEntry() != entry) {
                        abandonSession(createdSessionId)
                        return@launch
                    }
                    val intentSender = PendingIntent.getBroadcast(
                        service,
                        createdSessionId,
                        Intent(INSTALL_ACTION).setPackage(service.packageName),
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0,
                    ).intentSender
                    @SuppressLint("RequestInstallPackagesPolicy")
                    session.commit(intentSender)
                }
            } catch (e: Exception) {
                logcat(LogPriority.INFO, e) { "Failed to install extension ${entry.downloadId} ${entry.uri}" }
                sessionId?.let { abandonSession(it) }
                continueQueue(entry, InstallStep.Error)
            }
        }
    }

    private fun abandonSession(sessionId: Int) {
        if (activeSession?.second == sessionId) activeSession = null
        runCatching { packageInstaller.abandonSession(sessionId) }
    }

    override fun cancelEntry(entry: Entry): Boolean {
        activeSession?.let { (activeEntry, sessionId) ->
            if (activeEntry == entry) {
                // Abandon and advance: clearing the session first makes any late broadcast for
                // it fail validation instead of completing the next entry. Waiting for an
                // aborted broadcast that may never come (uncommitted session) would stick.
                abandonSession(sessionId)
            }
        }
        return true
    }

    override fun onDestroy() {
        service.unregisterReceiver(packageActionReceiver)
        scope.cancel()
        // Don't leave a committed session to complete unreported after the service dies
        activeSession?.let { (_, sessionId) -> abandonSession(sessionId) }
        super.onDestroy()
    }

    init {
        ContextCompat.registerReceiver(
            service,
            packageActionReceiver,
            IntentFilter(INSTALL_ACTION),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
    }
}

private const val INSTALL_ACTION = "PackageInstallerInstaller.INSTALL_ACTION"

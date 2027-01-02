package eu.kanade.presentation.more.settings.screen.about

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import eu.kanade.presentation.more.settings.widget.TextPreferenceWidget
import eu.kanade.tachiyomi.BuildConfig
import eu.kanade.tachiyomi.util.system.copyToClipboard
import eu.kanade.tachiyomi.util.system.toast
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.i18n.stringResource
import java.io.File
import java.security.MessageDigest

/**
 * Diagnostics section of the About screen (T-15.9, PROMPT 15).
 *
 * Five data points, all read at runtime from the device (nothing hardcoded):
 *
 * 1. `applicationId` — the delivered install identity (`app.mihonfix` for the release
 *    the user installs; a suffix like `.dev` here means a different, parallel build).
 * 2. `versionName` / `versionCode` — from the installed package, the same pair the CI
 *    verifier (T-15.1) checks against `app/build.gradle.kts`.
 * 3. Build SHA — `BuildConfig.COMMIT_SHA`, injected by `mihon.gradle.getLatestCommitSha()`
 *    (`git rev-parse --short HEAD`, see `gradle/build-logic/.../BuildInfo.kt`) — the same
 *    short sha that names the CI artifact `MihonFix-0.21.3-build-<sha>-...-arm64.apk`.
 * 4. Signing certificate SHA-256 — from the APK signature block at runtime, for every
 *    signer (not just the first); the stable fork certificate is
 *    `DE7889F34D731EF961794F0837B78B86D025387F20E036F357C94742D1296AD0`.
 * 5. sha256 of the installed APK file — computed ONLY on explicit tap (the file is
 *    ~35 MB; hashing at startup would waste time and battery). It covers the base APK
 *    only; when split APKs are installed the UI says so instead of implying full
 *    coverage.
 */
internal data class AboutDiagnostics(
    val packageName: String,
    val versionName: String,
    val versionCode: Long,
    val buildSha: String,
    val buildTime: String,
    val certSha256: String?,
    val sourceDir: String?,
    val splitCount: Int,
)

/** The one actionable diagnostic line (T-15.9), pure so it can be unit-tested. */
object AboutDiagnosticsLine {

    /** How many leading hex chars of the certificate make a recognizable fingerprint. */
    const val CERT_PREFIX_LENGTH = 8

    /**
     * Format (user spec): `MihonFix 0.21.3 (40) · app.mihonfix · build <sha> · <fecha> ·
     * cert DE7889F3… · apk sha256 <hash>`. [apkSha256] may be null ("no calculado"),
     * e.g. when the copy button is used before the explicit hash calculation.
     */
    fun summaryLine(
        appName: String,
        versionName: String,
        versionCode: Long,
        packageName: String,
        buildSha: String,
        buildTime: String,
        certSha256: String?,
        apkSha256: String?,
    ): String {
        val cert = certSha256?.take(CERT_PREFIX_LENGTH)?.plus("…") ?: "—"
        val apk = apkSha256 ?: "no calculado"
        return "$appName $versionName ($versionCode) · $packageName · " +
            "build $buildSha · $buildTime · cert $cert · apk sha256 $apk"
    }
}

private fun sha256Hex(bytes: ByteArray): String =
    MessageDigest.getInstance("SHA-256").digest(bytes)
        .joinToString(separator = "") { byte -> "%02X".format(byte.toInt() and 0xFF) }

/** Reads the four cheap data points; the APK hash is NOT computed here (explicit tap). */
@Suppress("DEPRECATION")
internal fun collectAboutDiagnostics(context: Context): AboutDiagnostics {
    val useSigningInfo = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P
    val packageInfo = context.packageManager.getPackageInfo(
        context.packageName,
        if (useSigningInfo) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES,
    )
    // All signers, not just the first: a multi-signed APK must not be reported
    // as if only its first certificate existed.
    val signers = if (useSigningInfo) {
        packageInfo.signingInfo?.apkContentsSigners?.toList()
    } else {
        packageInfo.signatures?.toList()
    } ?: emptyList()
    val certSha256 = signers.map { sha256Hex(it.toByteArray()) }
        .distinct()
        .joinToString(", ")
        .ifEmpty { null }
    val versionCode = if (useSigningInfo) packageInfo.longVersionCode else packageInfo.versionCode.toLong()
    return AboutDiagnostics(
        packageName = context.packageName,
        versionName = packageInfo.versionName ?: "unknown",
        versionCode = versionCode,
        buildSha = BuildConfig.COMMIT_SHA,
        buildTime = BuildConfig.BUILD_TIME,
        certSha256 = certSha256,
        sourceDir = packageInfo.applicationInfo?.sourceDir,
        splitCount = packageInfo.applicationInfo?.splitSourceDirs?.size ?: 0,
    )
}

/** sha256 of a file, streamed in 1 MiB chunks with progress reporting (0f..1f). */
internal suspend fun sha256OfFile(path: String, onProgress: (Float) -> Unit): String = withContext(Dispatchers.IO) {
    val file = File(path)
    val digest = MessageDigest.getInstance("SHA-256")
    val total = file.length()
    var read = 0L
    file.inputStream().use { input ->
        val buffer = ByteArray(1024 * 1024)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            digest.update(buffer, 0, count)
            read += count
            onProgress(if (total > 0) read.toFloat() / total else 1f)
        }
    }
    digest.digest().joinToString(separator = "") { byte -> "%02X".format(byte.toInt() and 0xFF) }
}

/** Collapsible DIAGNÓSTICO section of the About screen; collapsed by default. */
@Composable
internal fun AboutDiagnosticsSection(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // Collected off the main thread (PackageManager IPC does not belong in
    // composition); the interactive state below is saveable so a rotation
    // does not lose an expanded section or an already-computed hash.
    var diagnostics by remember { mutableStateOf<AboutDiagnostics?>(null) }
    LaunchedEffect(Unit) {
        diagnostics = withContext(Dispatchers.IO) { collectAboutDiagnostics(context) }
    }
    var expanded by rememberSaveable { mutableStateOf(false) }
    var apkSha256 by rememberSaveable { mutableStateOf<String?>(null) }
    // In-progress state is NOT saveable: on recreation the hashing coroutine
    // is gone, so a restored `true` would wedge the buttons and the progress
    // indicator forever. The result (apkSha256) stays saveable; the operation
    // state restarts with the composition.
    var hashing by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf(0f) }

    Column(modifier = modifier.fillMaxWidth()) {
        TextPreferenceWidget(
            title = stringResource(MR.strings.about_diagnostic_section),
            subtitle = stringResource(MR.strings.about_diagnostic_hint),
            onPreferenceClick = { expanded = !expanded },
        )
        val diagnostics = diagnostics
        if (expanded && diagnostics != null) {
            TextPreferenceWidget(
                title = stringResource(MR.strings.about_diagnostic_package),
                subtitle = diagnostics.packageName,
            )
            TextPreferenceWidget(
                title = stringResource(MR.strings.about_diagnostic_version),
                subtitle = "${diagnostics.versionName} · ${diagnostics.versionCode}",
            )
            TextPreferenceWidget(
                title = stringResource(MR.strings.about_diagnostic_build_sha),
                subtitle = diagnostics.buildSha,
            )
            TextPreferenceWidget(
                title = stringResource(MR.strings.about_diagnostic_build_time),
                subtitle = diagnostics.buildTime,
            )
            TextPreferenceWidget(
                title = stringResource(MR.strings.about_diagnostic_cert),
                subtitle = diagnostics.certSha256 ?: stringResource(MR.strings.about_diagnostic_unavailable),
            )
            TextPreferenceWidget(
                title = stringResource(MR.strings.about_diagnostic_apk_sha),
                subtitle = buildString {
                    append(apkSha256 ?: stringResource(MR.strings.about_diagnostic_not_calculated))
                    if (diagnostics.splitCount > 0) {
                        append(" · ")
                        append(
                            stringResource(
                                MR.strings.about_diagnostic_apk_sha_base_only,
                                diagnostics.splitCount,
                            ),
                        )
                    }
                },
            )
            if (hashing) {
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(
                    onClick = {
                        if (hashing) return@Button
                        hashing = true
                        progress = 0f
                        scope.launch {
                            try {
                                apkSha256 = computeApkSha256(diagnostics.sourceDir) { progress = it }
                            } finally {
                                hashing = false
                            }
                        }
                    },
                    enabled = !hashing && diagnostics.sourceDir != null,
                ) {
                    Text(stringResource(MR.strings.about_diagnostic_calculate))
                }
                Button(
                    onClick = {
                        if (hashing) return@Button
                        hashing = true
                        progress = 0f
                        scope.launch {
                            val sha256 = try {
                                apkSha256 ?: computeApkSha256(diagnostics.sourceDir) { progress = it }
                            } finally {
                                hashing = false
                            }
                            apkSha256 = sha256
                            val line = AboutDiagnosticsLine.summaryLine(
                                appName = "MihonFix",
                                versionName = diagnostics.versionName,
                                versionCode = diagnostics.versionCode,
                                packageName = diagnostics.packageName,
                                buildSha = diagnostics.buildSha,
                                buildTime = diagnostics.buildTime,
                                certSha256 = diagnostics.certSha256,
                                apkSha256 = sha256,
                            )
                            context.copyToClipboard("MihonFix diagnostics", line)
                            context.toast(MR.strings.about_diagnostic_copied)
                        }
                    },
                    enabled = !hashing,
                ) {
                    Text(stringResource(MR.strings.about_diagnostic_copy))
                }
            }
        }
    }
}

private suspend fun computeApkSha256(
    sourceDir: String?,
    onProgress: (Float) -> Unit,
): String? = sourceDir?.let { sha256OfFile(it, onProgress) }

/*
 * Emperor Scan extension APK — same in-fork build model as :extension-mhscans:
 * a plain `com.android.application` module whose manifest carries the
 * tachiyomi.* / tachiyomix.* meta-data the host's ExtensionLoader reads at
 * install time, signed with the same (debug) scheme as the app so CI emits an
 * installable APK without keystore secrets.
 *
 * source-api, okhttp, jsoup, kotlinx-serialization, webkit and injekt are
 * compileOnly: the host app provides them at runtime through the
 * PathClassLoader parent chain (:app → :data → :core:common), so they must
 * NOT be packaged in the extension APK — duplicates would clash with the
 * host's copies (and bloat a ~150KB APK to megabytes).
 */
plugins {
    alias(mihonx.plugins.android.application)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "eu.kanade.tachiyomi.extension.es.emperorscan"

    defaultConfig {
        applicationId = "eu.kanade.tachiyomi.extension.es.emperorscan"

        // MMmmNN convention: the previously shipped upstream APK was v1.6.74
        // (versionCode 106074). v1.6.75 added the in-fork module; v1.6.76 fixed
        // the listing parser (DTO wire field names — `series`/`content`/
        // `chapters`/`items`/`slug`/`label`/`url`/`cover_canonical`/etc. —
        // reconstructed incorrectly from R8-flattened dex, which made the
        // listing silently return 0 results); v1.6.77 drops the
        // sourcePreferences() call (the host's ConfigurableSourceKt facade was
        // stripped by R8 in release builds → NoClassDefFoundError on chapter
        // list parse) in favour of reading "source_$id" SharedPreferences
        // directly through Injekt. v1.6.78: reader/listing fixes shipped
        // without a comment entry. v1.6.79: audit block O corrections
        // (bridge name, component/origin validation, domain override).
        versionCode = 106079
        versionName = "1.6.79"
    }

    // Mirrors :app's signing hookup: when CI provides the repo keystore through env vars
    // (MIHON_GITHUB_RELEASE), the debug config is repointed at it so every build is signed
    // with the same key — a rebuilt APK then installs as an update over the previous one
    // instead of failing with a signature mismatch (random per-run debug key otherwise).
    // Audit O-11/O-48: a half-configured release signing must fail with a
    // clear message, not file(null)/NPE or a silently debug-signed APK
    // that cannot update over the stable-signed install. CI passes
    // -PrequireReleaseSigning=true so a missing keystore secret fails the
    // job instead of uploading an ephemeral debug-signed artifact.
    val requireReleaseSigning = providers.gradleProperty("requireReleaseSigning")
        .map { it.toBoolean() }
        .getOrElse(false)
    if (System.getenv("MIHON_GITHUB_RELEASE").toBoolean()) {
        val signingEnv = listOf("storeFile", "storePassword", "keyAlias", "keyPassword")
            .associateWith { System.getenv(it) }
        val missing = signingEnv.filterValues { it.isNullOrBlank() }.keys
        if (missing.isNotEmpty()) {
            throw GradleException(
                "MIHON_GITHUB_RELEASE is set but signing env vars are missing: " +
                    missing.joinToString() + ".",
            )
        }
        val storeFilePath = signingEnv.getValue("storeFile")!!
        if (!file(storeFilePath).exists()) {
            throw GradleException("Signing storeFile does not exist: $storeFilePath")
        }
        signingConfigs {
            named("debug") {
                storeFile = file(storeFilePath)
                storePassword = signingEnv["storePassword"]
                keyAlias = signingEnv["keyAlias"]
                keyPassword = signingEnv["keyPassword"]
            }
        }
    } else if (requireReleaseSigning) {
        throw GradleException(
            "requireReleaseSigning is true but MIHON_GITHUB_RELEASE signing env is not configured; " +
                "refusing to build a debug-signed release APK.",
        )
    }

    buildTypes {
        val debug = getByName("debug")

        release {
            // No minify: the manifest meta-data and the reflected source class
            // name must survive verbatim; the APK is already tiny.
            isMinifyEnabled = false

            // Same signing scheme as the app (app/build.gradle.kts signs
            // release with the debug config).
            signingConfig = debug.signingConfig
        }
    }
}

dependencies {
    // Host-provided at runtime (parent classloader). compileOnly keeps them
    // out of the APK.
    compileOnly(projects.sourceApi)

    // source-api's Page implements core:common's ProgressListener; that supertype
    // arrives here only as a non-leaking implementation() transitively, and Kotlin 2.5.0
    // (MISSING_DEPENDENCY_SUPERCLASS) requires it on the compile classpath.
    compileOnly(projects.core.common)

    // ConfigurableSource's setupPreferenceScreen(PreferenceScreen) — source-api
    // pulls androidx.preference as `implementation`, which does NOT leak to
    // consumers' compile classpath, so the extension needs it explicitly.
    compileOnly(libs.androidx.preference)

    // The multisrc parses the Astro `<script data-page=app>` Inertia payloads
    // with kotlinx.serialization — the host bundles it via :data.
    compileOnly(libs.kotlinx.serialization.json)

    // WebViewReader uses WebViewCompat.addWebMessageListener — the host
    // bundles androidx.webkit via :core:common.
    compileOnly(libs.androidx.webkit)

    // Context/SharedPreferences lookup (same as source-api's sourcePreferences()).
    compileOnly(libs.injekt)

    // Dispatchers for the headless WebView execution.
    compileOnly(libs.kotlinx.coroutines.core)

    compileOnly(libs.okhttp.core)
    compileOnly(libs.jsoup)
}

/*
 * MHScans extension APK — built inside the fork so it ships from the same CI that builds the
 * app, signed with the same keystore.
 *
 * It is a plain `com.android.application` module (extension APKs are applications, not
 * libraries) whose manifest carries the tachiyomi.* / tachiyomix.* meta-data the host's
 * ExtensionLoader reads at install time.
 *
 * source-api, okhttp and jsoup are compileOnly: the host app provides them at runtime through
 * the PathClassLoader parent chain, so they must NOT be packaged in the extension APK — that
 * would clash with the host's copies (and bloat a 100KB APK to megabytes).
 */
plugins {
    alias(mihonx.plugins.android.application)
}

android {
    namespace = "eu.kanade.tachiyomi.extension.es.mhscans"

    defaultConfig {
        applicationId = "eu.kanade.tachiyomi.extension.es.mhscans"

        // Follows the upstream convention MMmmNN: 1.6.71 was the previously shipped APK
        // (versionCode 106071). Bump the patch on every rebuild so Mihon offers the update.
        // 1.6.73: re-signed with the repo's stable CI keystore (update installs over prior
        // installs once the old debug-keyed APK is removed that one last time).
        // 1.6.74: audit block O corrections (domain override preference,
        // loud parse failures, slug/filter guards).
        versionCode = 106074
        versionName = "1.6.74"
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
            // No minify: the manifest meta-data and the reflected source class name must
            // survive verbatim, and the APK is already tiny (~100KB).
            isMinifyEnabled = false

            // Same signing scheme as the app (app/build.gradle.kts signs release with the
            // debug config — either the runner's default debug keystore or the repo-local
            // keystore.properties). A debug-signed extension APK installs fine; what matters
            // for Mihon is the extension's own meta-data, not signature parity with the host.
            signingConfig = debug.signingConfig
        }
    }
}

dependencies {
    // Host-provided at runtime (parent classloader). compileOnly keeps them out of the APK.
    // okhttp: only the core client/Request/Response types are referenced — the host's client
    // already carries the brotli/zstd interceptors, so the core artifact is all we compile against.
    compileOnly(projects.sourceApi)
    // source-api's Page implements core:common's ProgressListener; that supertype
    // arrives here only as a non-leaking implementation() transitively, and Kotlin 2.5.0
    // (MISSING_DEPENDENCY_SUPERCLASS) requires it on the compile classpath.
    compileOnly(projects.core.common)

    // ConfigurableSource's setupPreferenceScreen(PreferenceScreen) and the
    // Context/SharedPreferences lookup for the domain override — both
    // host-provided at runtime, same as :extension-emperorscan.
    compileOnly(libs.androidx.preference)
    compileOnly(libs.injekt)

    compileOnly(libs.okhttp.core)
    compileOnly(libs.jsoup)
}

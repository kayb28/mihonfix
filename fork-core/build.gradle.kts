// T-15.10 pilot (PROMPT 15): the fork's own JVM module — no Android plugin, no
// resources, no android.* import: decisions that belong to the fork compile and test
// here on plain JVM (see docs/ADR-001-aislamiento-fork-core.md).
plugins {
    // Kotlin is already on the buildscript classpath (root buildscript + build-logic),
    // so it must be applied by id WITHOUT a version — an alias with a version makes
    // Gradle fail with "already on the classpath with an unknown version" (run 46283227074).
    id("org.jetbrains.kotlin.jvm")
    alias(mihonx.plugins.spotless)
}

kotlin {
    jvmToolchain(21)
}

dependencies {
    // Pure JVM libraries only: the domain-override decisions need HttpUrl/Request.
    api(libs.okhttp.core)

    testImplementation(libs.bundles.test)
    testRuntimeOnly(libs.junit.platform.launcher)
}

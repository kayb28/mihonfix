// T-15.10 pilot (PROMPT 15): the fork's own JVM module — no Android plugin, no
// resources, no android.* import: decisions that belong to the fork compile and test
// here on plain JVM (see docs/ADR-001-aislamiento-fork-core.md).
plugins {
    alias(libs.plugins.kotlin.jvm)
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

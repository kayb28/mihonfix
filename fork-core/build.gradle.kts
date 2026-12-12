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
    // The description-search policy scores description pairs with NormalizedLevenshtein.
    api(libs.stringSimilarity)
    // The pre-rating filter (PreRatingFilterPolicy) fetches undecided descriptions
    // through an injected suspend fetcher, bounded by the caller's budget — pure JVM,
    // no Android (ADR-001 keeps holding: the fetch is injected, the decision is pure).
    api(libs.kotlinx.coroutines.core)

    testImplementation(libs.bundles.test)
    // runTest for the suspend filter tests.
    testImplementation(libs.kotlinx.coroutines.test)
    testRuntimeOnly(libs.junit.platform.launcher)
}

// The CI workflows run `./gradlew testDebugUnitTest` — an Android task name that does
// not exist in a JVM module. Registering that name here as an alias for `test` lets the
// SAME invocation pick up this module's tests without touching any workflow file
// (T-15.10 pilot; the T-15.5 migration will revisit this).
tasks.register("testDebugUnitTest") {
    group = "verification"
    dependsOn(tasks.named("test"))
}

// JUnit 5 (jupiter) tests: plain JVM modules must opt into the platform explicitly —
// Android modules get it from AGP (run 46287539308: "test task did not discover any tests").
tasks.withType<Test>().configureEach {
    useJUnitPlatform()
}

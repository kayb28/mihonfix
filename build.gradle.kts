import org.gradle.api.tasks.bundling.AbstractArchiveTask

buildscript {
    dependencies {
        classpath(libs.kotlin.gradle)
    }
}

plugins {
    alias(libs.plugins.aboutLibraries) apply false
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.kmp.library) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.android.test) apply false
    alias(libs.plugins.androidx.baselineProfile) apply false
    alias(libs.plugins.firebase.crashlytics) apply false
    alias(libs.plugins.google.services) apply false
    alias(libs.plugins.kotlin.compose.compiler) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.metro) apply false
    alias(libs.plugins.moko.resources) apply false
    alias(libs.plugins.sqldelight) apply false

    alias(mihonx.plugins.spotless)
}

val buildLogic: IncludedBuild = gradle.includedBuild("build-logic")
tasks {
    listOf("clean", "spotlessApply", "spotlessCheck").forEach { task ->
        named(task) {
            dependsOn(buildLogic.task(":$task"))
        }
    }
}

// Fork (T-15.6, PROMPT 15): reproducible archive defaults for Gradle Zip/Jar/Tar tasks —
// no timestamps from the build machine, stable entry order. Root-project scope: Gradle 9
// forbids configuring subproject tasks via `allprojects {}` (cross-project configuration),
// and the repo has no archive tasks outside this file today — when a module gains one it
// carries the same two lines (or the fork-core build-logic convention of T-15.10). The
// APK itself is packaged by AGP (zipflinger) and the CI artifacts are zipped by
// actions/upload-artifact: what those do about determinism is documented in AGENTS.md §2.
tasks.withType<AbstractArchiveTask>().configureEach {
    isPreserveFileTimestamps = false
    isReproducibleFileOrder = true
}

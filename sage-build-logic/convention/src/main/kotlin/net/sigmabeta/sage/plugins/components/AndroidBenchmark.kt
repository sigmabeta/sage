package net.sigmabeta.sage.plugins.components

import com.android.build.api.dsl.TestExtension
import org.gradle.api.Project

private const val BENCHMARK_TARGET_SDK = 36
private const val BENCHMARK_BUILD_TYPE = "benchmark"

/**
 * Defaults of a macrobenchmark test module: SDK levels, the Java level ([SageJava]), detekt and ktlint, the
 * AndroidX runner with emulator errors suppressed (remove the argument to run on hardware), a
 * self-instrumenting test APK, and a `benchmark` build type matching the app's by name.
 *
 * The build type is not debuggable: the harness's own Kotlin runs in this APK's process, and ART
 * runs a debuggable app's code several times slower, which skews what a scenario measures.
 */
internal fun Project.configureAndroidBenchmark(extension: TestExtension) {
    configureKotlinAndroidApp(extension)

    extension.apply {
        defaultConfig.apply {
            targetSdk = BENCHMARK_TARGET_SDK
            testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
            testInstrumentationRunnerArguments["androidx.benchmark.suppressErrors"] = "EMULATOR"
        }

        @Suppress("UnstableApiUsage")
        experimentalProperties["android.experimental.self-instrumenting"] = true

        buildTypes.create(BENCHMARK_BUILD_TYPE).apply {
            isDebuggable = false
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += listOf("release")
        }
    }
}

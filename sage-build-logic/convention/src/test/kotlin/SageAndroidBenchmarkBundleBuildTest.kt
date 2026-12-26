import groovy.json.JsonSlurper
import org.gradle.testkit.runner.BuildResult
import org.gradle.testkit.runner.GradleRunner
import org.gradle.testkit.runner.TaskOutcome
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Real builds of an app and its benchmark module, with the configuration cache and isolated projects on: what
 * `exportBenchmarkDeviceBundle` writes, and that it always holds the APKs of the current sources.
 */
class SageAndroidBenchmarkBundleBuildTest {
    private val dir: File = Files.createTempDirectory("benchmark-bundle").toFile().also { it.deleteOnExit() }
    private val bundle = File(dir, "build/perfbench-device/bundle")

    private fun write(path: String, text: String) {
        File(dir, path).apply { parentFile.mkdirs() }.writeText(text.trimIndent() + "\n")
    }

    private fun project(benchmarkAndroid: String = "", appAndroid: String = "") {
        val sdk = requireNotNull(System.getProperty("sage.test.androidSdk")?.takeIf { it.isNotBlank() }) {
            "The Android SDK location is unknown: set ANDROID_HOME, or sdk.dir in SAGE's local.properties"
        }
        write("local.properties", "sdk.dir=$sdk")
        write(
            "gradle.properties",
            """
            android.useAndroidX=true
            org.gradle.jvmargs=-Xmx3g
            org.gradle.unsafe.isolated-projects=true
            """,
        )
        write(
            "settings.gradle.kts",
            """
            pluginManagement {
                repositories {
                    google()
                    mavenCentral()
                    gradlePluginPortal()
                }
            }
            dependencyResolutionManagement {
                repositories {
                    google()
                    mavenCentral()
                }
                versionCatalogs {
                    create("libs") {
                        version("ktlintTool", "1.8.0")
                    }
                }
            }
            rootProject.name = "measured-app"
            include(":app", ":benchmark")
            """,
        )
        write("build.gradle.kts", "")
        write(
            "app/build.gradle.kts",
            """
            plugins {
                id("com.android.application")
            }

            android {
                namespace = "com.example.measured"
                compileSdk = 36
                defaultConfig {
                    minSdk = 26
                    versionCode = 7
                }
                buildTypes {
                    create("benchmark") { signingConfig = signingConfigs.getByName("debug") }
                }
                $appAndroid
            }
            """,
        )
        write("app/src/main/AndroidManifest.xml", "<manifest />")
        writeAppSource("First")
        write(
            "benchmark/build.gradle.kts",
            """
            plugins {
                id("sage.android.benchmark")
            }

            android {
                namespace = "com.example.measured.macro"
                targetProjectPath = ":app"
                defaultConfig {
                    testInstrumentationRunnerArguments["example.kept"] = "a, b"
                    testInstrumentationRunnerArguments.remove("androidx.benchmark.suppressErrors")
                }
                $benchmarkAndroid
            }
            """,
        )
    }

    private fun writeAppSource(className: String) =
        write("app/src/main/java/com/example/measured/Main.java", "package com.example.measured;\n\nclass $className {}")

    private fun runner(vararg arguments: String): GradleRunner =
        GradleRunner.create()
            .withProjectDir(dir)
            .withPluginClasspath()
            .withArguments(*arguments, "--configuration-cache", "--stacktrace", *mavenMirrorArguments())

    private fun export(vararg arguments: String): BuildResult =
        runner(EXPORT, "--into", bundle.absolutePath, *arguments).build()

    private fun bundleJson() = JsonSlurper().parse(File(bundle, "bundle.json")) as Map<*, *>

    private fun builtApk(path: String) = File(dir, path).walk().single { it.extension == "apk" }.readBytes()

    @Test
    fun `the bundle holds both APKs and the launch arguments the module ends up with`() {
        project()

        export("-Pandroid.testInstrumentationRunnerArguments.example.property=from a property")

        assertEquals(setOf("app-universal.apk", "test.apk", "bundle.json"), bundle.list().orEmpty().toSet())
        assertContentEquals(builtApk("app/build/outputs/apk/benchmark"), File(bundle, "app-universal.apk").readBytes())
        assertContentEquals(builtApk("benchmark/build/outputs/apk/benchmark"), File(bundle, "test.apk").readBytes())
        assertEquals(
            mapOf(
                "appPackage" to "com.example.measured",
                "appApks" to listOf(mapOf("file" to "app-universal.apk", "abi" to null, "versionCode" to 7)),
                "testPackage" to "com.example.measured.macro",
                "testApk" to "test.apk",
                "instrumentationTarget" to "com.example.measured.macro",
                "runner" to "androidx.test.runner.AndroidJUnitRunner",
                "runnerArguments" to mapOf("example.kept" to "a, b", "example.property" to "from a property"),
                "installOptions" to emptyList<String>(),
            ),
            bundleJson(),
        )
    }

    @Test
    fun `a changed app is exported again, reusing the configuration`() {
        project()
        export()
        val first = File(bundle, "app-universal.apk").readBytes()

        assertEquals(TaskOutcome.UP_TO_DATE, export().task(EXPORT)?.outcome)

        writeAppSource("Second")
        File(bundle, "left-behind.apk").writeText("from an earlier build")
        val second = export()

        assertTrue("Reusing configuration cache." in second.output, second.output)
        assertEquals(TaskOutcome.SUCCESS, second.task(EXPORT)?.outcome)
        val exported = File(bundle, "app-universal.apk").readBytes()
        assertContentEquals(builtApk("app/build/outputs/apk/benchmark"), exported)
        assertFalse(first.contentEquals(exported))
        assertFalse(File(bundle, "left-behind.apk").exists())
    }

    @Test
    fun `an app split by ABI exports every APK with its ABI`() {
        project(
            appAndroid = """splits.abi { isEnable = true; reset(); include("arm64-v8a", "x86_64"); isUniversalApk = true }""",
            benchmarkAndroid = """installation.installOptions.add("--no-streaming")""",
        )

        export()

        val apks = (bundleJson()["appApks"] as List<*>).map { it as Map<*, *> }
        assertEquals(
            mapOf("app-arm64-v8a.apk" to "arm64-v8a", "app-x86_64.apk" to "x86_64", "app-universal.apk" to null),
            apks.associate { it["file"].toString() to it["abi"]?.toString() },
        )
        apks.forEach { assertTrue(File(bundle, it["file"].toString()).isFile, "$it") }
        assertEquals(listOf("--no-streaming"), bundleJson()["installOptions"])
    }

    @Test
    fun `a module AGP would launch another way is refused by name`() {
        project(
            benchmarkAndroid = """
                testOptions.execution = "ANDROIDX_TEST_ORCHESTRATOR"
                testOptions.animationsDisabled = true
            """,
        )

        val result = runner(EXPORT).buildAndFail()

        assertTrue("testOptions.execution = ANDROIDX_TEST_ORCHESTRATOR" in result.output, result.output)
        assertTrue("testOptions.animationsDisabled = true" in result.output, result.output)
        assertFalse(File(dir, "benchmark/build/outputs/device-bundle/benchmark/bundle.json").exists())
    }

    private companion object {
        const val EXPORT = ":benchmark:exportBenchmarkDeviceBundle"
    }
}

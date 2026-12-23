import org.gradle.testkit.runner.TaskOutcome
import java.io.File
import java.util.zip.ZipFile
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Real builds of an app module that turns on `sageAndroidApp { telemetryEndpoint }`, with the configuration cache and
 * isolated projects on: which variants package the endpoint and write token, and where else the token ends up.
 */
class SageAndroidAppTelemetryEndpointBuildTest {
    private val build = TelemetryTestBuild("telemetry-asset")

    /** An app module with a `benchmark` build type that takes everything from `release`. */
    private fun project(sageAndroidApp: String = "sageAndroidApp { telemetryEndpoint = true }") {
        val sdk = requireNotNull(System.getProperty("sage.test.androidSdk")?.takeIf { it.isNotBlank() }) {
            "The Android SDK location is unknown: set ANDROID_HOME, or sdk.dir in SAGE's local.properties"
        }
        build.write("local.properties", "sdk.dir=$sdk")
        build.write(
            "gradle.properties",
            """
            android.useAndroidX=true
            org.gradle.jvmargs=-Xmx1536m
            org.gradle.unsafe.isolated-projects=true
            """,
        )
        build.writeSettings(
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
            rootProject.name = "reporting-app"
            include(":app")
            """,
        )
        build.write("build.gradle.kts", "")
        build.write(
            "app/build.gradle.kts",
            """
            plugins {
                id("sage.android.app")
            }

            android {
                namespace = "com.example.reporting"
                buildTypes {
                    create("benchmark") { initWith(getByName("release")) }
                }
            }

            $sageAndroidApp
            """,
        )
        // An Activity, which R8 keeps: a bundle needs code, and a minified app without an entry point has none.
        build.write(
            "app/src/main/AndroidManifest.xml",
            """
            <manifest xmlns:android="http://schemas.android.com/apk/res/android">
                <application>
                    <activity android:name=".MainActivity" android:exported="false" />
                </application>
            </manifest>
            """,
        )
        build.write(
            "app/src/main/kotlin/com/example/reporting/MainActivity.kt",
            """
            package com.example.reporting

            class MainActivity : android.app.Activity()
            """,
        )
    }

    /** The asset in [variant]'s APK, or null when it packages none. */
    private fun packagedAsset(variant: String): String? {
        val apk = File(build.dir, "app/build/outputs/apk/$variant").listFiles().orEmpty().single { it.extension == "apk" }
        return zipText(apk, "assets/telemetry.properties")
    }

    /** The asset in the release bundle, which is what a Play upload sends. */
    private fun bundledAsset(): String? {
        val bundle = File(build.dir, "app/build/outputs/bundle/release").listFiles().orEmpty().single { it.extension == "aab" }
        return zipText(bundle, "base/assets/telemetry.properties")
    }

    private fun zipText(file: File, path: String): String? = ZipFile(file).use { zip ->
        zip.getEntry(path)?.let { entry -> zip.getInputStream(entry).reader().readText() }
    }

    @Test
    fun `an app that does not turn it on gets no task and no asset, whatever the environment holds`() {
        project(sageAndroidApp = "")

        val result = build.run(":app:tasks", "--all", ":app:assembleRelease", environment = BOTH_VARIABLES)

        assertFalse("TelemetryConfig" in result.output, result.output)
        assertNull(packagedAsset("release"))
    }

    @Test
    fun `only the release build type carries the endpoint, and debug and a benchmark made from release are blank`() {
        project()

        val result = build.run(":app:assemble", environment = BOTH_VARIABLES)

        assertEquals("url=$TEST_ENDPOINT\ntoken=$TEST_TOKEN\n", packagedAsset("release"))
        listOf("debug", "benchmark").forEach { variant -> assertEquals(BLANK, packagedAsset(variant), variant) }
        assertFalse(TEST_TOKEN in result.output, "the token is in the build's output")
    }

    @Test
    fun `the token reaches neither the build cache nor Gradle's records of the task inputs`() {
        project()

        // --info logs why each task runs, which is where a changed input would show.
        build.run(":app:assembleRelease", environment = BOTH_VARIABLES)
        val rotated = build.run(
            ":app:assembleRelease",
            "--info",
            environment = BOTH_VARIABLES + (TELEMETRY_TOKEN_VARIABLE to ROTATED_TOKEN),
        )

        assertEquals("url=$TEST_ENDPOINT\ntoken=$ROTATED_TOKEN\n", packagedAsset("release"))
        assertTrue(build.buildCacheEntries().isNotEmpty(), "the build cache was not used")
        listOf(TEST_TOKEN, ROTATED_TOKEN).forEach { token ->
            assertEquals(emptyList(), build.buildCacheEntriesWith(token))
            assertEquals(emptyList(), build.gradleStateWith(token))
            assertFalse(token in rotated.output, "the token is in the build's output")
        }
    }

    @Test
    fun `a release bundle carries the endpoint, and its token reaches neither the build cache nor Gradle's records`() {
        project()

        build.run(":app:bundleRelease", environment = BOTH_VARIABLES)
        assertEquals("url=$TEST_ENDPOINT\ntoken=$TEST_TOKEN\n", bundledAsset())
        // The second build takes the configuration from the cache, and --info logs why each task runs.
        val rotated = build.run(
            ":app:bundleRelease",
            "--info",
            environment = BOTH_VARIABLES + (TELEMETRY_TOKEN_VARIABLE to ROTATED_TOKEN),
        )

        assertEquals("url=$TEST_ENDPOINT\ntoken=$ROTATED_TOKEN\n", bundledAsset())
        assertTrue(build.buildCacheEntries().isNotEmpty(), "the build cache was not used")
        listOf(TEST_TOKEN, ROTATED_TOKEN).forEach { token ->
            assertEquals(emptyList(), build.buildCacheEntriesWith(token))
            assertEquals(emptyList(), build.gradleStateWith(token))
            assertFalse(token in rotated.output, "the token is in the build's output")
        }
    }

    @Test
    fun `Gradle properties of any spelling are ignored`() {
        project()

        build.run(
            GENERATE_RELEASE,
            "-P$TELEMETRY_URL_VARIABLE=$TEST_ENDPOINT",
            "-P$TELEMETRY_TOKEN_VARIABLE=$TEST_TOKEN",
            "-Psage.telemetry.build.url=$TEST_ENDPOINT",
            "-Psage.telemetry.build.token=$TEST_TOKEN",
        )

        assertEquals(BLANK, generatedReleaseAsset())
    }

    @Test
    fun `the task reruns when a value changes, on the same cached configuration, and is up to date otherwise`() {
        project()
        build.run(GENERATE_RELEASE, environment = BOTH_VARIABLES)

        val same = build.run(GENERATE_RELEASE, environment = BOTH_VARIABLES)
        assertEquals(TaskOutcome.UP_TO_DATE, same.task(GENERATE_RELEASE)?.outcome)

        val rotated = build.run(GENERATE_RELEASE, environment = BOTH_VARIABLES + (TELEMETRY_TOKEN_VARIABLE to ROTATED_TOKEN))
        assertTrue("Reusing configuration cache." in rotated.output, rotated.output)
        assertEquals(TaskOutcome.SUCCESS, rotated.task(GENERATE_RELEASE)?.outcome)
        assertEquals("url=$TEST_ENDPOINT\ntoken=$ROTATED_TOKEN\n", generatedReleaseAsset())

        val unset = build.run(GENERATE_RELEASE)
        assertTrue("Reusing configuration cache." in unset.output, unset.output)
        assertEquals(BLANK, generatedReleaseAsset())
    }

    private fun generatedReleaseAsset(): String =
        File(build.dir, "app/build/generated").walk().single { it.name == "telemetry.properties" }.readText()

    private companion object {
        const val GENERATE_RELEASE = ":app:generateReleaseTelemetryConfig"
        const val ROTATED_TOKEN = "wt-rotated-canary-89"
        const val BLANK = "url=\ntoken=\n"
    }
}

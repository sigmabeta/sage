import org.gradle.testkit.runner.BuildResult
import org.gradle.testkit.runner.GradleRunner
import org.gradle.testkit.runner.TaskOutcome
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Real builds of a `sage.kmp` module, `:lib`, checked by `androidApiCheck` against the real Android API signature,
 * with the configuration cache on. The check reads the Android target's main classes, so it covers
 * `jvmSharedMain` (`src/main/java`), which Android lint does not read, and leaves the desktop-only `jvmMain` alone.
 *
 * The signature version comes from SAGE's own catalog. Needs the Android SDK (`sage.test.androidSdk`, which the
 * build passes from `ANDROID_HOME`, `ANDROID_SDK_ROOT` or SAGE's `local.properties`) and the google() and
 * mavenCentral() repositories.
 */
class SageKmpAndroidApiCheckTest {
    private val dir: File = Files.createTempDirectory("kmp-android-api-check").toFile().also { it.deleteOnExit() }

    private fun write(path: String, text: String) {
        File(dir, path).apply { parentFile.mkdirs() }.writeText(text.trimIndent() + "\n")
    }

    /** A version from SAGE's catalog; the test runs in `sage-build-logic/convention`. */
    private fun catalogVersion(name: String): String {
        val line = File("../../gradle/libs.versions.toml").readLines().first { it.startsWith("$name = ") }
        return line.substringAfter('"').substringBefore('"')
    }

    private fun project() {
        val sdk = requireNotNull(System.getProperty("sage.test.androidSdk")?.takeIf { it.isNotBlank() }) {
            "The Android SDK location is unknown: set ANDROID_HOME, or sdk.dir in SAGE's local.properties"
        }
        write("local.properties", "sdk.dir=$sdk")
        write("gradle.properties", "org.gradle.jvmargs=-Xmx3g")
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
                        version("ktlintTool", "${catalogVersion("ktlintTool")}")
                        version("gummyBears", "${catalogVersion("gummyBears")}")
                    }
                }
            }
            rootProject.name = "kmp-api-check"
            include(":lib")
            """,
        )
        write("build.gradle.kts", "")
        write(
            "lib/build.gradle.kts",
            """
            plugins {
                id("sage.kmp")
            }

            kotlin {
                android {
                    namespace = "com.example.lib"
                }
            }
            """,
        )
    }

    /** Kotlin in [sourceDir] (relative to `:lib`) that imports `java.nio.file`. */
    private fun source(sourceDir: String, name: String, body: String) =
        File(dir, "lib/$sourceDir/com/example/lib/$name.kt").apply {
            parentFile.mkdirs()
            writeText(
                "package com.example.lib\n\nimport java.nio.file.Files\nimport java.nio.file.Path\n\n" +
                    body.trimIndent() + "\n",
            )
        }

    private fun runner(): GradleRunner = GradleRunner.create()
        .withProjectDir(dir)
        .withPluginClasspath()
        .withArguments(":lib:androidApiCheck", "--configuration-cache", "--stacktrace", *mavenMirrorArguments())

    private fun BuildResult.outcome(): TaskOutcome? = task(":lib:androidApiCheck")?.outcome

    @Test
    fun `a call to Files writeString in src main java fails the check and names the call`() {
        project()
        source(
            "src/main/java",
            "Writer",
            """
            fun write(path: Path, text: String) {
                Files.writeString(path, text)
            }
            """,
        )

        val result = runner().buildAndFail()

        assertEquals(TaskOutcome.FAILED, result.outcome(), result.output)
        assertTrue("call(s) to an API Android lacks at min SDK 26" in result.output, result.output)
        assertTrue(
            "com/example/lib/WriterKt.class:7: Undefined reference: java.nio.file.Path " +
                "java.nio.file.Files.writeString(java.nio.file.Path, CharSequence, java.nio.file.OpenOption[])" in result.output,
            result.output,
        )
    }

    // The passing case also holds the two calls the check leaves alone: the same call in desktop-only jvmMain, and a
    // guarded Android API above min SDK in androidMain, which is Android lint's to check (it reads the guard).
    @Test
    fun `bytes in src main java, jvmMain code and a guarded Android call pass`() {
        project()
        source(
            "src/main/java",
            "Writer",
            """
            fun write(path: Path, text: String) {
                Files.write(path, text.toByteArray(Charsets.UTF_8))
            }
            """,
        )
        source(
            "src/jvmMain/kotlin",
            "DesktopWriter",
            """
            fun writeOnDesktop(path: Path, text: String) {
                Files.writeString(path, text)
            }
            """,
        )
        source(
            "src/androidMain/kotlin",
            "Thermal",
            """
            fun thermalStatus(context: android.content.Context): Int? {
                val power = context.getSystemService(android.os.PowerManager::class.java)
                return if (android.os.Build.VERSION.SDK_INT >= 29 && power != null) power.currentThermalStatus else null
            }
            """,
        )

        val result = runner().build()

        assertEquals(TaskOutcome.SUCCESS, result.outcome(), result.output)
    }
}

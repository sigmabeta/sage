import org.gradle.testkit.runner.GradleRunner
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull

/**
 * A real R8 build of an app module that declares nothing about minification, with the configuration cache and isolated
 * projects on: SAGE's shared rules and the module's own reach R8 in `release` and in a `benchmark` made from it.
 *
 * The app has no Voyager, so this also covers the shared rule that names its `Screen`.
 */
class SageAndroidAppReleaseShrinkingBuildTest {
    private val dir: File = Files.createTempDirectory("release-shrinking-build").toFile().also { it.deleteOnExit() }

    private fun write(path: String, text: String) {
        File(dir, path).apply { parentFile.mkdirs() }.writeText(text.trimIndent() + "\n")
    }

    private fun project() {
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
            rootProject.name = "shrunk-app"
            include(":app")
            """,
        )
        write("build.gradle.kts", "")
        write(
            "app/build.gradle.kts",
            """
            plugins {
                id("sage.android.app")
            }

            android {
                namespace = "com.example.shrunk"
                buildTypes {
                    create("benchmark") { initWith(getByName("release")) }
                }
            }
            """,
        )
        // Nothing uses Ordinary, so it is in the mapping only if R8 read this file.
        write("app/proguard-rules.pro", "-keep,allowobfuscation class com.example.shrunk.Ordinary")
        write(
            "app/src/main/AndroidManifest.xml",
            """
            <manifest xmlns:android="http://schemas.android.com/apk/res/android">
                <application>
                    <activity android:name=".MainActivity" android:exported="false" />
                </application>
            </manifest>
            """,
        )
        write(
            "app/src/main/kotlin/com/example/shrunk/MainActivity.kt",
            """
            package com.example.shrunk

            import android.app.Activity
            import android.os.Bundle

            class MainActivity : Activity() {
                override fun onCreate(savedInstanceState: Bundle?) {
                    super.onCreate(savedInstanceState)
                    if (intent.action == null) throw ReachableException("no action")
                }
            }

            class ReachableException(message: String) : RuntimeException(message)

            class Ordinary
            """,
        )
    }

    /** What R8 called [className] in [variant]'s mapping, or null when the mapping doesn't have it. */
    private fun mappedName(variant: String, className: String): String? =
        File(dir, "app/build/outputs/mapping/$variant/mapping.txt").readLines()
            .firstOrNull { it.startsWith("$className -> ") }
            ?.substringAfter(" -> ")
            ?.removeSuffix(":")

    @Test
    fun `the shared rules keep a reachable exception's name, while an ordinary class is renamed`() {
        project()

        val result = GradleRunner.create()
            .withProjectDir(dir)
            .withPluginClasspath()
            .withArguments(
                ":app:minifyReleaseWithR8",
                ":app:minifyBenchmarkWithR8",
                "--configuration-cache",
                "--stacktrace",
                *mavenMirrorArguments(),
            )
            .build()

        listOf("release", "benchmark").forEach { variant ->
            assertEquals(EXCEPTION, mappedName(variant, EXCEPTION), variant)
            assertNotEquals(ORDINARY, assertNotNull(mappedName(variant, ORDINARY), variant), variant)
        }
        listOf("voyager", "warning:", "missing class").forEach { complaint ->
            assertFalse(result.output.contains(complaint, ignoreCase = true), result.output)
        }
    }

    private companion object {
        const val EXCEPTION = "com.example.shrunk.ReachableException"
        const val ORDINARY = "com.example.shrunk.Ordinary"
    }
}

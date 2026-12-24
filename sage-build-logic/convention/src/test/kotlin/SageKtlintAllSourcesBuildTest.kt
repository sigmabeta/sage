import org.gradle.testkit.runner.GradleRunner
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * A real `ktlintCheck` of a `sage.kmp` module under `sage.analyseAllSources=true` and without a JS target, which must
 * still read the JS source sets, next to the common ones. The files have a finding each, because a source set that
 * ktlint doesn't read passes.
 */
class SageKtlintAllSourcesBuildTest {
    private val dir: File = Files.createTempDirectory("ktlint-all-sources").toFile().also { it.deleteOnExit() }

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
        write("gradle.properties", "org.gradle.jvmargs=-Xmx3g\nsage.analyseAllSources=true")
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
            rootProject.name = "ktlint-all-sources"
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

    @Test
    fun `ktlintCheck reads the common and the JS source sets`() {
        project()
        val files = listOf("commonMain", "commonTest", "jsMain", "jsTest").map { sourceSet ->
            "src/$sourceSet/kotlin/com/example/lib/In${sourceSet.replaceFirstChar(Char::uppercase)}.kt"
        }
        files.forEach { write("lib/$it", "package com.example.lib\n\nval spaced  = 1") }

        val result = GradleRunner.create()
            .withProjectDir(dir)
            .withPluginClasspath()
            .withArguments(":lib:ktlintCheck", "--continue", "--configuration-cache", *mavenMirrorArguments())
            .buildAndFail()

        files.forEach { file ->
            assertTrue("$file:3:12 Unnecessary long whitespace" in result.output, "$file has no finding:\n${result.output}")
        }
    }
}

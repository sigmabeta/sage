import org.gradle.testkit.runner.GradleRunner
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * A real build of a `sage.android.native` module with no Android SDK: no `local.properties`, and neither
 * `ANDROID_HOME` nor `ANDROID_SDK_ROOT` in the environment. With `-Psage.android.skipNative=true` the module
 * configures and creates its tasks, because AGP has no CMake build to resolve an NDK or SDK for.
 */
class SageAndroidNativeSkipBuildTest {
    private val dir: File = Files.createTempDirectory("android-native-skip").toFile().also { it.deleteOnExit() }

    private fun write(path: String, text: String) {
        File(dir, path).apply { parentFile.mkdirs() }.writeText(text.trimIndent() + "\n")
    }

    private fun project() {
        write(
            "gradle.properties",
            """
            android.useAndroidX=true
            org.gradle.jvmargs=-Xmx3g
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
                        library("kotlin-stdlib", "org.jetbrains.kotlin", "kotlin-stdlib").version("2.5.0")
                    }
                }
            }
            rootProject.name = "native-skip"
            include(":library")
            """,
        )
        write("build.gradle.kts", "")
        write(
            "library/build.gradle.kts",
            """
            plugins {
                id("sage.android.native")
            }

            android {
                namespace = "com.example.nativeskip"
                defaultConfig {
                    ndk {
                        abiFilters += listOf("arm64-v8a", "x86_64")
                    }
                    externalNativeBuild.cmake.arguments += "-DSAGE_TEST=ON"
                }
            }
            """,
        )
        write("library/src/main/cpp/CMakeLists.txt", "cmake_minimum_required(VERSION 3.22.1)")
    }

    @Test
    fun `with skipNative a native module configures without an Android SDK`() {
        project()

        val result = GradleRunner.create()
            .withProjectDir(dir)
            .withPluginClasspath()
            .withEnvironment(System.getenv() - setOf("ANDROID_HOME", "ANDROID_SDK_ROOT"))
            .withArguments(
                ":library:tasks",
                "--all",
                "-Psage.android.skipNative=true",
                "--stacktrace",
                *mavenMirrorArguments(),
            )
            .build()

        assertTrue("assembleDebug" in result.output, result.output)
    }
}

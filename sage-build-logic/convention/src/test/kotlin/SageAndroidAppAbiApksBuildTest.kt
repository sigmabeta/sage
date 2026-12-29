import org.gradle.testkit.runner.GradleRunner
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/** A real app build with `abiApks = true`: the release-apk collector writes exactly the two ABI APKs. */
class SageAndroidAppAbiApksBuildTest {
    private val dir: File = Files.createTempDirectory("abi-apks-build").toFile().also { it.deleteOnExit() }

    private fun write(path: String, text: String) {
        File(dir, path).apply { parentFile.mkdirs() }.writeText(text.trimIndent() + "\n")
    }

    private fun git(vararg args: String) {
        val command = listOf("git", "-c", "user.name=t", "-c", "user.email=t@example.com", "-c", "commit.gpgsign=false") + args
        val process = ProcessBuilder(command).directory(dir).redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().readText()
        check(process.waitFor() == 0) { "git ${args.toList()} failed: $output" }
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
            rootProject.name = "abi-app"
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

            sageAndroidApp {
                abiApks = true
            }

            android {
                namespace = "com.example.abiapks"
            }
            """,
        )
        write("app/src/main/AndroidManifest.xml", "<manifest />")
        write(".gitignore", "build/\n.gradle/\nlocal.properties")
        git("init", "-q")
        git("add", "-A")
        git("commit", "-q", "-m", "first")
    }

    @Test
    fun `a release builds exactly the arm64-v8a and x86_64 APKs and no universal APK`() {
        project()

        GradleRunner.create()
            .withProjectDir(dir)
            .withPluginClasspath()
            .withArguments(":app:assembleRelease", ":app:collectReleaseApks", "--stacktrace", *mavenMirrorArguments())
            .build()

        val collected = File(dir, "app/build/outputs/release-apks").list().orEmpty()
            .filter { it.endsWith(".apk") }
            .toSet()
        assertEquals(setOf("abi-app-0.0.0-dev-arm64-v8a.apk", "abi-app-0.0.0-dev-x86_64.apk"), collected)
    }
}

import org.gradle.testkit.runner.GradleRunner
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * A real build of an app module with isolated projects on. The release APK collector's default prefix reads the root
 * project's name through Gradle's isolated view ([org.gradle.api.Project.getIsolated]), so configuration succeeds.
 *
 * [SageAndroidAppReleaseApksTest] covers the prefix wiring; here, the configuration-cache pass under isolated projects
 * proves [net.sigmabeta.sage.plugins.components.configureCollectReleaseApksTask] uses no unsafe project access.
 */
class SageAndroidAppReleaseApksBuildTest {
    private val dir: File = Files.createTempDirectory("release-apks-build").toFile().also { it.deleteOnExit() }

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
            org.gradle.isolated-projects=true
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
                // The conventions read versions from the app's catalog.
                versionCatalogs {
                    create("libs") {
                        version("ktlintTool", "1.8.0")
                    }
                }
            }
            rootProject.name = "isolated-app"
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
                namespace = "com.example.releaseapks"
            }
            """,
        )
    }

    @Test
    fun `the default prefix is the root project name under isolated projects`() {
        project()

        val first = GradleRunner.create()
            .withProjectDir(dir)
            .withPluginClasspath()
            .withArguments(":app:help", "--configuration-cache", "--stacktrace", *mavenMirrorArguments())
            .build()

        assertTrue("Isolated Projects" in first.output, first.output)

        val second = GradleRunner.create()
            .withProjectDir(dir)
            .withPluginClasspath()
            .withArguments(":app:help", "--configuration-cache", "--stacktrace", *mavenMirrorArguments())
            .build()

        assertTrue("Reusing configuration cache." in second.output, second.output)
    }
}
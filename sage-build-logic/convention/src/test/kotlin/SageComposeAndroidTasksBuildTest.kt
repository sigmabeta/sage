import org.gradle.testkit.runner.GradleRunner
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * `tasks --all` in a real build of a Compose Android library that leaves Android resources out of its unit tests, which
 * is the default. It creates every task, as an IDE sync does. The Android Gradle Plugin 9.5.0 and 9.5.1 throw while
 * creating a Compose preview task in such a module; see https://issuetracker.google.com/issues/572377862.
 */
class SageComposeAndroidTasksBuildTest {
    private val dir: File = Files.createTempDirectory("compose-android-tasks").toFile().also { it.deleteOnExit() }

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
                        from(files("${File("../../gradle/libs.versions.toml").canonicalFile.invariantSeparatorsPath}"))
                    }
                }
            }
            rootProject.name = "compose-android-tasks"
            include(":library")
            """,
        )
        write("build.gradle.kts", "")
        write(
            "library/build.gradle.kts",
            """
            plugins {
                id("sage.android")
                id("sage.compose.android")
            }

            android {
                namespace = "com.example.composetasks"
            }
            """,
        )
    }

    @Test
    fun `tasks --all lists the tasks of a Compose Android library`() {
        project()

        val result = GradleRunner.create()
            .withProjectDir(dir)
            .withPluginClasspath()
            .withArguments(":library:tasks", "--all", "--stacktrace", *mavenMirrorArguments())
            .build()

        assertTrue("assembleDebug" in result.output, result.output)
    }
}

import com.android.build.api.dsl.KotlinMultiplatformAndroidLibraryExtension
import com.android.build.api.dsl.LibraryExtension
import dev.detekt.gradle.Detekt
import org.gradle.api.Project
import org.gradle.api.internal.project.ProjectInternal
import org.gradle.api.plugins.ExtensionAware
import org.gradle.kotlin.dsl.configure
import org.jetbrains.kotlin.gradle.dsl.KotlinMultiplatformExtension
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SageDetektReportsTest {
    private fun project(plugin: String, configure: Project.() -> Unit = {}): Project {
        val sdk = requireNotNull(System.getProperty("sage.test.androidSdk")?.takeIf { it.isNotBlank() }) {
            "The Android SDK location is unknown: set ANDROID_HOME, or sdk.dir in SAGE's local.properties"
        }
        val dir = Files.createTempDirectory("detekt-reports").toFile().also { it.deleteOnExit() }
        File(dir, "local.properties").writeText("sdk.dir=$sdk\n")
        return sageTestProjectIn(directory = dir, gitInit = true, plugin).also { project ->
            project.configure()
            (project as ProjectInternal).evaluate()
        }
    }

    private fun Project.detektTasks(): List<Detekt> = tasks.withType(Detekt::class.java).toList()

    private fun Project.assertOnlySarifIsOff() {
        val tasks = detektTasks()
        assertTrue(tasks.isNotEmpty(), "no detekt tasks")
        tasks.forEach { task ->
            assertFalse(task.reports.sarif.required.get(), "${task.path} sarif")
            assertTrue(task.reports.checkstyle.required.get(), "${task.path} checkstyle")
            assertTrue(task.reports.html.required.get(), "${task.path} html")
            assertTrue(task.reports.markdown.required.get(), "${task.path} markdown")
        }
    }

    @Test
    fun `an Android module writes no SARIF report and keeps the other three`() {
        val project = project("sage.android") {
            extensions.getByType(LibraryExtension::class.java).namespace = "com.example.lib"
        }

        project.assertOnlySarifIsOff()
    }

    @Test
    fun `a JVM module writes no SARIF report and keeps the other three`() {
        val project = project("sage.jvm")

        project.assertOnlySarifIsOff()
    }

    @Test
    fun `a KMP module writes no SARIF report and keeps the other three`() {
        val project = project("sage.kmp") {
            extensions.getByType(KotlinMultiplatformExtension::class.java).let { kotlin ->
                (kotlin as ExtensionAware).extensions.configure(KotlinMultiplatformAndroidLibraryExtension::class.java) {
                    namespace = "com.example.lib"
                }
            }
        }

        project.assertOnlySarifIsOff()
    }

    @Test
    fun `a browser app writes no SARIF report and keeps the other three`() {
        val project = project("sage.js.app") {
            extensions.getByType(SageJsAppExtension::class.java).apply {
                outputFileName.set("app.js")
                buildInfoPackage.set("com.example.js")
            }
        }

        project.assertOnlySarifIsOff()
    }

    @Test
    fun `a module can turn the SARIF report back on`() {
        val project = project("sage.jvm") {
            tasks.withType(Detekt::class.java).configureEach {
                reports.sarif.required.set(true)
            }
        }

        val tasks = project.detektTasks()
        assertTrue(tasks.isNotEmpty(), "no detekt tasks")
        tasks.forEach { task -> assertEquals(true, task.reports.sarif.required.get(), task.path) }
    }
}

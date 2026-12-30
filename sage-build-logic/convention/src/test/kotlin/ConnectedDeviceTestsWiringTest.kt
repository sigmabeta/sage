@file:Suppress("DEPRECATION")

import com.android.build.api.dsl.ApplicationExtension
import com.android.build.api.dsl.KotlinMultiplatformAndroidLibraryExtension
import com.android.build.api.dsl.LibraryExtension
import com.android.build.api.dsl.TestExtension
import com.android.build.gradle.internal.tasks.DeviceProviderInstrumentTestTask
import net.sigmabeta.sage.plugins.components.CheckConnectedDeviceTestsAction
import org.gradle.api.Describable
import org.gradle.api.Project
import org.gradle.api.internal.project.ProjectInternal
import org.gradle.api.plugins.ExtensionAware
import org.gradle.kotlin.dsl.configure
import org.gradle.testfixtures.ProjectBuilder
import org.jetbrains.kotlin.gradle.dsl.KotlinMultiplatformExtension
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * Each base plugin registers the connected device test check on its module's AGP connected test task:
 * `sage.android` and `sage.android.app` on `connectedDebugAndroidTest`, `sage.android.benchmark` on
 * `connectedBenchmarkAndroidTest`, and `sage.kmp` on `connectedAndroidDeviceTest` when the module declares a
 * device test component.
 */
class ConnectedDeviceTestsWiringTest {
    private fun androidSdk(): String = requireNotNull(System.getProperty("sage.test.androidSdk")?.takeIf(String::isNotBlank)) {
        "The Android SDK location is unknown: set ANDROID_HOME, or sdk.dir in SAGE's local.properties"
    }

    private fun evaluated(plugin: String, configure: Project.() -> Unit): Project {
        val dir = Files.createTempDirectory("device-test-wiring").toFile().also { it.deleteOnExit() }
        File(dir, "local.properties").writeText("sdk.dir=${androidSdk()}\n")
        File(dir, "src/main").mkdirs()
        val project = sageTestProjectIn(dir, gitInit = false, plugin)
        project.configure()
        (project as ProjectInternal).evaluate()
        return project
    }

    private fun assertChecked(project: Project, taskName: String) {
        val task = project.tasks.getByName(taskName)
        assertIs<DeviceProviderInstrumentTestTask>(task, "${project.path}:$taskName")
        val actions = task.actions.map { (it as? Describable)?.displayName ?: it.javaClass.name }
        assertTrue(
            CheckConnectedDeviceTestsAction.displayName in actions,
            "${task.path} does not carry the connected device test check: $actions",
        )
    }

    @Test
    fun `sage android checks connectedDebugAndroidTest`() {
        val project = evaluated("sage.android") {
            extensions.getByType(LibraryExtension::class.java).namespace = "com.example.library"
        }

        assertChecked(project, "connectedDebugAndroidTest")
    }

    @Test
    fun `sage android app checks connectedDebugAndroidTest`() {
        val project = evaluated("sage.android.app") {
            extensions.getByType(ApplicationExtension::class.java).namespace = "com.example.app"
        }

        assertChecked(project, "connectedDebugAndroidTest")
    }

    @Test
    fun `sage android benchmark checks connectedBenchmarkAndroidTest`() {
        val dir = Files.createTempDirectory("device-test-wiring-benchmark").toFile().also { it.deleteOnExit() }
        File(dir, "local.properties").writeText("sdk.dir=${androidSdk()}\n")
        val root = ProjectBuilder.builder().withProjectDir(dir).withName("root").build()
        (root as ProjectInternal).evaluate()
        val appDir = File(dir, "app").apply { mkdirs() }
        val app = sageTestChildProject(root, "app", appDir, "sage.android.app")
        app.extensions.getByType(ApplicationExtension::class.java).apply {
            namespace = "com.example.target"
            buildTypes.create("benchmark") { signingConfig = signingConfigs.getByName("debug") }
        }
        (app as ProjectInternal).evaluate()
        val benchmarkDir = File(dir, "benchmark").apply { mkdirs() }
        val benchmark = sageTestChildProject(root, "benchmark", benchmarkDir, "sage.android.benchmark")
        benchmark.extensions.getByType(TestExtension::class.java).apply {
            namespace = "com.example.benchmark"
            targetProjectPath = ":app"
        }
        (benchmark as ProjectInternal).evaluate()

        assertChecked(benchmark, "connectedBenchmarkAndroidTest")
    }

    @Test
    fun `sage kmp checks connectedAndroidDeviceTest`() {
        val project = evaluated("sage.kmp") {
            extensions.configure<KotlinMultiplatformExtension> {
                (this as ExtensionAware).extensions.configure(KotlinMultiplatformAndroidLibraryExtension::class.java) {
                    namespace = "com.example.kmp"
                    withDeviceTest {
                        instrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
                    }
                }
            }
        }

        assertChecked(project, "connectedAndroidDeviceTest")
    }
}

import com.android.build.api.dsl.LibraryExtension
import net.sigmabeta.sage.plugins.components.namespaceFromPath
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.artifacts.dsl.DependencyHandler
import org.gradle.api.tasks.testing.Test
import org.gradle.kotlin.dsl.configure
import org.gradle.kotlin.dsl.create
import org.gradle.kotlin.dsl.dependencies
import org.gradle.kotlin.dsl.withType

/**
 * What a screenshot module says about itself, as `sageScreenshot { }`.
 *
 * A notation is a project path (`":core:ui:previews"`) or anything `dependencies` accepts, such as
 * a type-safe project accessor or a catalog entry.
 */
abstract class SageScreenshotExtension(private val project: Project) {
    /** The module holding the app's previews and test support: an `implementation` dependency. */
    fun previews(notation: Any) = add("implementation", notation)

    /**
     * Modules whose Compose resources (strings, fonts) the previews read.
     *
     * Compose Multiplatform packages an Android module's `composeResources` as Android assets only,
     * off the JVM unit-test classpath, so under Paparazzi every string and font falls back to its key
     * or default face. A resource module exposes a `composeResourcesElements` configuration, a
     * classpath-shaped jar of its resources; each module here contributes it to the test classpath.
     * The dependency is declarative and carries its own build dependency, so it is safe under the
     * configuration cache and isolated projects, unlike a cross-project task reference.
     */
    fun resources(vararg paths: String) = paths.forEach { path ->
        project.dependencies.add(
            "testImplementation",
            project.dependencies.project(mapOf("path" to path, "configuration" to RESOURCES_CONFIGURATION)),
        )
    }

    /** Anything else the screenshot tests need, as `implementation` dependencies. */
    fun implementation(vararg notations: Any) = notations.forEach { add("implementation", it) }

    private fun add(configuration: String, notation: Any) {
        project.dependencies.add(configuration, notation.asDependency(project.dependencies))
    }

    private fun Any.asDependency(handler: DependencyHandler): Any =
        if (this is String && startsWith(":")) handler.project(mapOf("path" to this)) else this

    internal companion object {
        const val RESOURCES_CONFIGURATION = "composeResourcesElements"
    }
}

/**
 * Convention for a Paparazzi screenshot module: an Android library whose tests render screens
 * through the real list pipeline with fixed fake data and snapshot them.
 *
 * It contributes the namespace (from the module path), Paparazzi, SAGE's `appcomm` and `list`, and
 * the Paparazzi report workaround. A module adds its previews module, the modules whose resources
 * the previews read, and whatever else it needs:
 *
 * ```
 * plugins { id("sage.screenshot") }
 *
 * sageScreenshot {
 *     previews(":core:ui:previews")
 *     resources(":core:strings:real")
 *     implementation(projects.features.home)
 * }
 * ```
 */
class SageScreenshotModulePlugin : Plugin<Project> {
    override fun apply(target: Project) {
        with(target) {
            with(pluginManager) {
                apply("sage.android")
                apply("sage.compose.android")
                apply("app.cash.paparazzi")
            }

            extensions.configure<LibraryExtension> {
                namespace = namespaceFromPath()
            }

            extensions.create<SageScreenshotExtension>("sageScreenshot", target)

            dependencies {
                add("implementation", sageModule(":common:appcomm"))
                add("implementation", sageModule(":common:list"))
            }

            disablePaparazziTestReports()
        }
    }

    /**
     * Turns off the test report that crashes on Gradle 9.
     *
     * Paparazzi's HTML reporter calls Gradle internals that Gradle 9.x changed or removed, for
     * example `TestResultsProvider.hasOutput(...)`, so the task fails after the snapshots have
     * already been recorded or verified. Tracked in cashapp/paparazzi#2111 (Gradle 9.1), #2182 and
     * #2227 (Gradle 9.3), with the fix targeted at Paparazzi 2.0.0-alpha05.x. The JUnit XML report
     * is switched off with it, as in the modules this convention replaced.
     *
     * To remove: once the Paparazzi version in the catalog is one that ships that fix, delete this
     * function and its call, then run `verifyPaparazziDebug` on a screenshot module with a
     * failing golden (change a fixture) on the Gradle version in use. If the task fails with the
     * golden's diff and no `NoSuchMethodError` or `NoClassDefFoundError` from
     * `app.cash.paparazzi.gradle.reporting`, the workaround is no longer needed. The failing run
     * matters: a run with only passing goldens also succeeds with the bug present.
     *
     * Checked on 2026-12-01 with Paparazzi 2.0.0-alpha05.1 on Gradle 9.6.0: with this function off, a
     * module with one wrong golden failed with that golden's assertion and the HTML report was written,
     * so the workaround looks removable; it stays until a consumer's CI confirms.
     */
    private fun Project.disablePaparazziTestReports() {
        tasks.withType<Test>().configureEach {
            reports.html.required.set(false)
            reports.junitXml.required.set(false)
        }
    }
}

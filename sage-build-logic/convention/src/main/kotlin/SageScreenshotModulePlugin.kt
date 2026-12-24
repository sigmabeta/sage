import com.android.build.api.dsl.LibraryExtension
import net.sigmabeta.sage.plugins.components.namespaceFromPath
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.artifacts.dsl.DependencyHandler
import org.gradle.kotlin.dsl.configure
import org.gradle.kotlin.dsl.create
import org.gradle.kotlin.dsl.dependencies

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
            project.dependencies.project(mapOf("path" to path, "configuration" to SAGE_COMPOSE_RESOURCES_ELEMENTS)),
        )
    }

    /** Anything else the screenshot tests need, as `implementation` dependencies. */
    fun implementation(vararg notations: Any) = notations.forEach { add("implementation", it) }

    private fun add(configuration: String, notation: Any) {
        project.dependencies.add(configuration, notation.asDependency(project.dependencies))
    }

    private fun Any.asDependency(handler: DependencyHandler): Any =
        if (this is String && startsWith(":")) handler.project(mapOf("path" to this)) else this
}

/**
 * Convention for a Paparazzi screenshot module: an Android library whose tests render screens
 * through the real list pipeline with fixed fake data and snapshot them.
 *
 * It contributes the namespace (from the module path), Paparazzi, and SAGE's `appcomm` and
 * `list`. A module adds its previews module, the modules whose resources the previews read, and
 * whatever else it needs:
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
        }
    }
}

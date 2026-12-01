import com.android.build.api.dsl.LibraryExtension
import net.sigmabeta.sage.plugins.components.configureKotlinAndroid
import net.sigmabeta.sage.plugins.components.libs
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.kotlin.dsl.configure
import org.gradle.kotlin.dsl.dependencies

/**
 * The logging module, as a dependency notation. In SAGE's own build it is the project; a build that
 * includes SAGE substitutes the external coordinate, so its modules keep that.
 */
private fun Project.loggingDependency(): Any =
    if (isolated.rootProject.name == "SAGE") {
        dependencies.project(mapOf("path" to ":common:logging"))
    } else {
        "net.sigmabeta.sage:logging"
    }

class SageAndroidModulePlugin : Plugin<Project> {
    override fun apply(target: Project) {
        with(target) {
            with(pluginManager) {
                apply("com.android.library")
                apply("io.gitlab.arturbosch.detekt")
            }

            extensions.configure<LibraryExtension> {
                configureKotlinAndroid(this)
            }

            dependencies {
                add("implementation", libs.findLibrary("kotlin.stdlib").get())
                add("implementation", loggingDependency())
            }
        }
    }
}

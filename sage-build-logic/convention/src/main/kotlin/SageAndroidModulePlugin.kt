import com.android.build.api.dsl.LibraryExtension
import net.sigmabeta.sage.plugins.components.configureKotlinAndroid
import net.sigmabeta.sage.plugins.components.libs
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.kotlin.dsl.configure
import org.gradle.kotlin.dsl.dependencies

/**
 * The logging module, as a dependency notation. Inside SAGE's own build (standalone: SAGE is the
 * root project) it is the project; a build that includes SAGE as a composite substitutes the
 * external coordinate itself, and so does every other consumer, so they keep the coordinate.
 */
private fun Project.loggingDependency(): Any =
    if (rootProject.name == "SAGE" && findProject(":common:logging") != null) {
        project(":common:logging")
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

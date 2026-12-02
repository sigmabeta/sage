import com.android.build.api.dsl.ApplicationExtension
import net.sigmabeta.sage.plugins.components.configureAndroidComposeApp
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.kotlin.dsl.configure

/**
 * `sage.compose.android.app`: turns Compose on for an application module. Apply it with, or
 * instead of, `sage.android.app`. It adds no dependencies and no compiler configuration: the apps
 * differ on both, so they stay in the module.
 */
class SageComposeAndroidAppPlugin : Plugin<Project> {
    override fun apply(target: Project) {
        with(target) {
            pluginManager.apply("sage.android.app")
            pluginManager.apply("org.jetbrains.kotlin.plugin.compose")

            extensions.configure<ApplicationExtension> {
                configureAndroidComposeApp(this)
            }
        }
    }
}

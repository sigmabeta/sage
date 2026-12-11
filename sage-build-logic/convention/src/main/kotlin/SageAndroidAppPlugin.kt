import com.android.build.api.dsl.ApplicationExtension
import com.android.build.api.variant.ApplicationAndroidComponentsExtension
import net.sigmabeta.sage.plugins.components.configureCollectReleaseApksTask
import net.sigmabeta.sage.plugins.components.configureKotlinAndroidApp
import net.sigmabeta.sage.plugins.components.configurePrintApksTask
import net.sigmabeta.sage.plugins.versioning.configureStandardAppVersioning
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.kotlin.dsl.configure

/**
 * `sage.android.app`: the defaults an Android application module repeats. Everything is set when
 * the plugin is applied, so the module's own `android {}` block overrides it. The application id,
 * signing, build config fields and proguard files stay in the module.
 *
 * Versioning is SAGE's standard ([configureStandardAppVersioning]): a release's release variants are versioned
 * from the `X.Y.Z` tag HEAD is on by the app-versioning plugin, which this applies; a nightly's by its date; and
 * everything else with the synthetic dev version.
 */
class SageAndroidAppPlugin : Plugin<Project> {
    override fun apply(target: Project) {
        with(target) {
            pluginManager.apply("com.android.application")

            extensions.configure<ApplicationExtension> {
                configureKotlinAndroidApp(this)
                defaultConfig.targetSdk = APP_TARGET_SDK
            }

            extensions.configure<ApplicationAndroidComponentsExtension> {
                configurePrintApksTask(this)
            }

            configureStandardAppVersioning()

            extensions.configure<ApplicationAndroidComponentsExtension> {
                configureCollectReleaseApksTask(this)
            }
        }
    }
}

private const val APP_TARGET_SDK = 36

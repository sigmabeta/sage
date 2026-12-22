import org.gradle.api.Plugin
import org.gradle.api.initialization.Settings

/**
 * For the settings of SAGE's own build, which declares its repositories and catalog itself: only the
 * `sageSettings` extension. Applying it also loads the Android and Kotlin plugins from the same class loader as
 * an app that applies `sage.settings`, so the app's modules and SAGE's share their artifact transforms.
 */
class SageBuildSettingsPlugin : Plugin<Settings> {
    override fun apply(settings: Settings) {
        settings.extensions.create("sageSettings", SageSettingsExtension::class.java, settings)
    }
}

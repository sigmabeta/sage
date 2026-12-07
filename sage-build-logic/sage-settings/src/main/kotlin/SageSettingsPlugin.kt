import org.gradle.api.Plugin
import org.gradle.api.initialization.Settings
import org.gradle.api.initialization.resolve.RepositoriesMode

/** Settings every SAGE app shares. The app keeps its name, its modules and its included builds. */
class SageSettingsPlugin : Plugin<Settings> {
    override fun apply(settings: Settings) {
        val extension = settings.extensions.create("sageSettings", SageSettingsExtension::class.java, settings)
        extension.remoteBuildCacheFromConfiguration()
        settings.copyLocalProperties()
        settings.enableFeaturePreview("TYPESAFE_PROJECT_ACCESSORS")
        settings.declarePluginRepositories()
        settings.declareLibrarySources()
    }

    /** Must run before the submodule's build is configured: its Android modules read `sdk.dir` from the copy. */
    private fun Settings.copyLocalProperties() {
        providers.of(LocalPropertiesCopy::class.java) {
            parameters.source.set(layout.settingsDirectory.file(LOCAL_PROPERTIES))
            parameters.copy.set(layout.settingsDirectory.file("$SAGE_DIRECTORY/$LOCAL_PROPERTIES"))
        }.get()
    }

    /** An app that lists plugin repositories itself keeps its list, order included. */
    private fun Settings.declarePluginRepositories() = with(pluginManagement.repositories) {
        if (isEmpty()) {
            google()
            mavenCentral()
            gradlePluginPortal()
        }
    }

    private fun Settings.declareLibrarySources() = dependencyResolutionManagement {
        repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
        repositories {
            google()
            mavenCentral()
        }
        versionCatalogs {
            create("libs") {
                from(layout.settingsDirectory.files("$SAGE_DIRECTORY/gradle/libs.versions.toml"))
            }
        }
    }

    private companion object {
        const val SAGE_DIRECTORY = "sage"
        const val LOCAL_PROPERTIES = "local.properties"
    }
}

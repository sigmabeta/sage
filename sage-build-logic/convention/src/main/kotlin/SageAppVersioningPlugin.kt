import org.gradle.api.Plugin
import org.gradle.api.Project

/**
 * Makes `net.sigmabeta.sage.plugins.versioning` ([net.sigmabeta.sage.plugins.versioning.AppVersioning] and its
 * layout types) visible to the build script of the app that applies it. Gradle puts a plugin's classes, and so
 * the rest of `sage-build-logic`, on a script's classpath only when the script applies one of its plugins; an
 * app that applies none of the `sage.*` ones needs this to call the helper from its `appVersioning { }` block.
 * It configures nothing.
 */
class SageAppVersioningPlugin : Plugin<Project> {
    override fun apply(target: Project) = Unit
}

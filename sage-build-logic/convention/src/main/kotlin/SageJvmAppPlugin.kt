import net.sigmabeta.sage.plugins.versioning.AppPlatform
import net.sigmabeta.sage.plugins.versioning.PrintAppVersion
import net.sigmabeta.sage.plugins.versioning.optionValue
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.jvm.tasks.Jar
import org.gradle.kotlin.dsl.getByType
import org.gradle.kotlin.dsl.withType

/**
 * A module of a JVM service or command-line tool: its jars carry the app version of the build's mode
 * (`docs/app-versioning.md`), with nothing for the module to declare.
 *
 * - Applies `sage.app.versioning`, so `sageAppVersion` and `printAppVersion` are there too; `printAppVersion`
 *   prints the desktop version when no `--platform` is given.
 * - Stamps `Implementation-Version` into the manifest of every [Jar] task with the version's name, which a running
 *   service reads back through `Package.getImplementationVersion()`.
 *
 * The version is `sageAppVersion.desktop`, with platform digit 2: a service or tool ships as JVM artifacts the way the
 * desktop app does, and the standard layout's platform digits are frozen, so it shares the desktop's rather than
 * taking a new one. The name is a release's tag, a nightly's date, or `0.0.0-dev` in a dev build.
 *
 * Neither `project.version` nor the archives' file names carry the version. Assigning `project.version` needs the
 * value while the build configures, and the configuration cache stores an archive's file name with the task graph, so
 * either would make a release read git then, and a new tag would discard the cached configuration. Archives keep the
 * name the module gives them (no version, while `project.version` is unset). Only a release reads git, and only when a
 * jar task writes its manifest.
 *
 * It applies no Kotlin, Compose or `application` plugin, so it goes beside `sage.jvm` (or the module's own base),
 * on every module whose jar a running service reads its version from. It configures only the module that applies it.
 */
class SageJvmAppPlugin : Plugin<Project> {
    override fun apply(target: Project) {
        with(target) {
            pluginManager.apply(SageAppVersioningPlugin::class.java)
            val versionName = extensions.getByType<SageAppVersionExtension>().desktop.map { it.name }

            tasks.named("printAppVersion", PrintAppVersion::class.java) {
                platform.convention(AppPlatform.Desktop.optionValue())
            }

            tasks.withType<Jar>().configureEach {
                // Gradle reads a provider in the manifest when it writes the jar. Declared as an input too, so a new
                // version always rebuilds the jar.
                inputs.property(IMPLEMENTATION_VERSION_INPUT, versionName)
                manifest.attributes(mapOf(IMPLEMENTATION_VERSION to versionName))
            }
        }
    }

    private companion object {
        const val IMPLEMENTATION_VERSION = "Implementation-Version"
        const val IMPLEMENTATION_VERSION_INPUT = "sageImplementationVersion"
    }
}

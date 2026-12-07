import net.sigmabeta.sage.plugins.versioning.AppPlatform
import net.sigmabeta.sage.plugins.versioning.AppVersion
import net.sigmabeta.sage.plugins.versioning.PrintAppVersion
import net.sigmabeta.sage.plugins.versioning.appVersion
import net.sigmabeta.sage.plugins.versioning.appVersionSource
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.provider.Provider
import javax.inject.Inject

/**
 * `sageAppVersion` in a module that applies `sage.app.versioning`: the standard tag-derived version of each
 * platform, as configuration-cache-safe providers. A desktop app reads it for its package version and in-app
 * name; Android gets the same scheme from `sage.android.app` and the browser app from `sage.js.app` without it.
 */
abstract class SageAppVersionExtension @Inject constructor(private val project: Project) {
    /** The desktop (JVM) app's version: platform digit 2. */
    val desktop: Provider<AppVersion> get() = forPlatform(AppPlatform.Desktop)

    /** The browser app's version: platform digit 3. */
    val web: Provider<AppVersion> get() = forPlatform(AppPlatform.Web)

    fun forPlatform(platform: AppPlatform): Provider<AppVersion> = project.appVersion(platform)
}

/**
 * Adds the `sageAppVersion` extension, and makes `net.sigmabeta.sage.plugins.versioning` (the layouts and
 * helpers) visible to the build script of the module that applies it: Gradle puts a plugin's classes, and so the
 * rest of `sage-build-logic`, on a script's classpath only when the script applies one of its plugins.
 */
class SageAppVersioningPlugin : Plugin<Project> {
    override fun apply(target: Project) {
        target.extensions.create("sageAppVersion", SageAppVersionExtension::class.java, target)
        // `./gradlew -q :<module>:printAppVersion --platform=web` prints name=, code= and packageVersion= lines.
        target.tasks.register("printAppVersion", PrintAppVersion::class.java) {
            description = "Prints the standard version of one platform (--platform=android|desktop|web) as key=value lines."
            group = "help"
            android.set(target.appVersionSource(AppPlatform.Android))
            desktop.set(target.appVersionSource(AppPlatform.Desktop))
            web.set(target.appVersionSource(AppPlatform.Web))
        }
    }
}

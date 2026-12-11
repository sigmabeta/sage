import net.sigmabeta.sage.plugins.versioning.AppPlatform
import net.sigmabeta.sage.plugins.versioning.AppVersion
import net.sigmabeta.sage.plugins.versioning.PrintAppVersion
import net.sigmabeta.sage.plugins.versioning.VersioningMode
import net.sigmabeta.sage.plugins.versioning.appVersion
import net.sigmabeta.sage.plugins.versioning.versioningMode
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.provider.Provider
import javax.inject.Inject

/**
 * `sageAppVersion` in a module that applies `sage.app.versioning`: each platform's version in the build's
 * [VersioningMode] (release, nightly or dev), as configuration-cache-safe providers. A desktop app reads it for its
 * package version and in-app name; Android gets the same scheme from `sage.android.app` and the browser app from
 * `sage.js.app` without it.
 */
abstract class SageAppVersionExtension @Inject constructor(private val project: Project) {
    /**
     * True in a nightly build (`SAGE_NIGHTLY_DATE` or `-Psage.versioning.nightly`). A nightly is a separate app, so a
     * desktop app gives it its own package name: `packageName = if (sageAppVersion.nightly.get()) "app-nightly" else
     * "app"`, or the same through a provider where the DSL takes one. Android's release variants get `.nightly` on
     * their applicationId from `sage.android.app`.
     */
    val nightly: Provider<Boolean>
        get() = (project.versioningMode() is VersioningMode.Nightly).let { nightly -> project.provider { nightly } }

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
            description = "Prints the version of one platform (--platform=android|desktop|web) in the build's mode as key=value lines."
            group = "help"
            android.set(target.appVersion(AppPlatform.Android))
            desktop.set(target.appVersion(AppPlatform.Desktop))
            web.set(target.appVersion(AppPlatform.Web))
        }
    }
}

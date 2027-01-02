import net.sigmabeta.sage.plugins.buildinfo.BuildInfoSettings
import net.sigmabeta.sage.plugins.buildinfo.defaults
import net.sigmabeta.sage.plugins.buildinfo.registerGenerateBuildInfo
import net.sigmabeta.sage.plugins.components.SageJava
import net.sigmabeta.sage.plugins.desktop.DEFAULT_SPLASH_IMAGE
import net.sigmabeta.sage.plugins.desktop.GenerateDesktopBuildInfo
import net.sigmabeta.sage.plugins.desktop.configureDebugStripesIcons
import net.sigmabeta.sage.plugins.desktop.configureDesktopReleaseShrinking
import net.sigmabeta.sage.plugins.desktop.configureDesktopRuntime
import net.sigmabeta.sage.plugins.desktop.configureDesktopSplash
import net.sigmabeta.sage.plugins.desktop.configureTelemetryObject
import net.sigmabeta.sage.plugins.desktop.installBuildInfoFile
import net.sigmabeta.sage.plugins.desktop.packageVersionFrom
import net.sigmabeta.sage.plugins.telemetry.TelemetryEndpointSettings
import net.sigmabeta.sage.plugins.versioning.AppPlatform
import net.sigmabeta.sage.plugins.versioning.VersioningMode
import net.sigmabeta.sage.plugins.versioning.versioningMode
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.TaskProvider
import org.gradle.kotlin.dsl.configure
import org.gradle.kotlin.dsl.create
import org.gradle.kotlin.dsl.getByType
import org.jetbrains.kotlin.gradle.dsl.KotlinJvmProjectExtension
import org.jetbrains.kotlin.gradle.dsl.KotlinMultiplatformExtension

/**
 * What `sage.desktop.app` needs to know about the desktop app. Set it in the `sageDesktopApp` block: at least
 * `buildInfoPackage`. The build info settings ([BuildInfoSettings]) default to the override prefixes
 * `SAGE_DESKTOP_BUILD` and `sage.desktop.build`. With `telemetryEndpoint` a `TelemetryBuildConfig` object is generated
 * into `buildInfoPackage` ([TelemetryEndpointSettings]).
 */
abstract class SageDesktopAppExtension :
    BuildInfoSettings,
    TelemetryEndpointSettings {
    /**
     * What a Linux deb's `Depends` field says about Java; blank omits it. The default names Debian's and Ubuntu's
     * package, or any other that provides the versioned `java-runtime` they give each Java.
     */
    abstract val linuxDebDepends: Property<String>

    /**
     * What a Linux rpm's `Requires` tag says about Java; blank omits it. The default takes any package that provides
     * a new enough `java`, whose epoch is 1 on Fedora, or the package by name where a distribution numbers it otherwise.
     */
    abstract val linuxRpmRequires: Property<String>

    /**
     * Whether ProGuard also optimizes the release packages it shrinks; false by default. It makes them a little smaller,
     * and can break bytecode that a library's rules don't protect and put wrong line numbers in stack traces.
     */
    abstract val optimizeRelease: Property<Boolean>

    /**
     * The image Java shows from process start until the app's window draws, in `run`, `runRelease` and every package: a
     * PNG, GIF or JPEG. By default `src/main/splash/splash.png`, when that file exists; without an image there is no
     * splash. An app with a `-splash:` of its own in `compose.desktop.application`'s `jvmArgs` keeps that one, and this
     * image is not used. One set on the `run` task itself is not seen, and this image then wins. In a dev build the
     * image is stamped with debug stripes ([SageDesktopAppPlugin]).
     */
    abstract val splashImage: RegularFileProperty
}

/**
 * The module of a desktop (JVM) application: its version, with nothing for the app to declare.
 *
 * - Applies `sage.app.versioning`, so `sageAppVersion.desktop` is there too.
 * - Generates a `DesktopBuildInfo` object (version name and code of the build's mode with platform digit 2, build
 *   time, branch, commit) into the JVM main source set: `main` under `org.jetbrains.kotlin.jvm`, `jvmMain` under
 *   `org.jetbrains.kotlin.multiplatform`.
 * - With `sageDesktopApp { telemetryEndpoint = true }`, generates a `TelemetryBuildConfig` object there too.
 * - When `org.jetbrains.compose` is applied, versions the jpackage tasks from the desktop version, unless the
 *   app's `nativeDistributions` block sets a version itself.
 * - Then also puts every module the building JDK can link into the runtime image, unless the app lists its own, and
 *   allows native access in the app's JVM arguments.
 * - Then also gives ProGuard, which shrinks Compose's release packages, the rules they need
 *   ([configureDesktopReleaseShrinking]).
 * - Then also shows the app's `splashImage`, if it has one, from process start ([configureDesktopSplash]).
 * - In a dev build (neither release nor nightly), stamps a band of diagonal black and white warning stripes on the
 *   splash and on every square PNG under `icons/` in the main resources ([StampDebugStripes]); the processed
 *   resources take the stamped icons, and the installers' `.icns` and `.ico` icon files stay unmarked. Release and
 *   nightly builds have no such task and keep the app's own files byte for byte.
 * - Then also installs a `build-info.properties` with the branch, full commit and commit time in the Linux packages
 *   ([installBuildInfoFile]).
 *
 * It applies no Kotlin, Compose or packaging plugin: the module keeps `sage.jvm` (or its own base), the Compose
 * plugins and its `compose.desktop.application {}` block, if it packages at all. Only a release reads git for the
 * version, and only when a task needs it, never while the build configures. A nightly's `packageName` is the app's
 * to set, from `sageAppVersion.nightly`.
 */
class SageDesktopAppPlugin : Plugin<Project> {
    override fun apply(target: Project) {
        with(target) {
            pluginManager.apply(SageAppVersioningPlugin::class.java)
            val app = extensions.create<SageDesktopAppExtension>("sageDesktopApp")
            app.defaults(environmentPrefix = "SAGE_DESKTOP_BUILD", propertyPrefix = "sage.desktop.build")
            app.telemetryEndpoint.convention(false)
            app.optimizeRelease.convention(false)
            val defaultSplash = file(DEFAULT_SPLASH_IMAGE)
            app.splashImage.convention(layout.file(provider { defaultSplash.takeIf { it.isFile } }))
            val java = SageJava.VERSION.majorVersion
            app.linuxDebDepends.convention("openjdk-$java-jre | java-runtime (>= $java)")
            app.linuxRpmRequires.convention("(java >= 1:$java or java-$java-openjdk)")

            val generateDesktopBuildInfo = registerGenerateDesktopBuildInfo(app)
            val debugStripes = versioningMode() == VersioningMode.Dev
            pluginManager.withPlugin("org.jetbrains.kotlin.jvm") {
                extensions.configure<KotlinJvmProjectExtension> {
                    sourceSets.named("main") { kotlin.srcDir(generateDesktopBuildInfo) }
                }
                if (debugStripes) configureDebugStripesIcons()
            }
            pluginManager.withPlugin("org.jetbrains.kotlin.multiplatform") {
                extensions.configure<KotlinMultiplatformExtension> {
                    sourceSets.matching { it.name == "jvmMain" }.configureEach { kotlin.srcDir(generateDesktopBuildInfo) }
                }
            }

            configureTelemetryObject(app.telemetryEndpoint, app.buildInfoPackage)

            val desktopVersion = extensions.getByType<SageAppVersionExtension>().desktop
            pluginManager.withPlugin("org.jetbrains.compose") {
                packageVersionFrom(desktopVersion.map { it.packageVersion })
                configureDesktopRuntime()
                configureDesktopReleaseShrinking(app.optimizeRelease)
                configureDesktopSplash(app.splashImage, debugStripes)
                installBuildInfoFile(app)
                configureLinuxSystemJvmPackages(app)
            }
        }
    }

    private fun Project.registerGenerateDesktopBuildInfo(app: SageDesktopAppExtension): TaskProvider<GenerateDesktopBuildInfo> =
        registerGenerateBuildInfo("generateDesktopBuildInfo", GenerateDesktopBuildInfo::class.java, app, AppPlatform.Desktop, "desktopBuildInfo") {
            description = "Generates DesktopBuildInfo.kt from overrides, or the latest git tag and branch/commit/time."
        }
}

import io.gitlab.arturbosch.detekt.extensions.DetektExtension
import net.sigmabeta.sage.plugins.components.configureKtlint
import net.sigmabeta.sage.plugins.components.useSystemNode
import net.sigmabeta.sage.plugins.versioning.AppPlatform
import net.sigmabeta.sage.plugins.versioning.AppVersion
import net.sigmabeta.sage.plugins.versioning.appVersionSource
import net.sigmabeta.sage.plugins.web.GenerateWebBuildInfo
import net.sigmabeta.sage.plugins.web.SageWebBundle
import net.sigmabeta.sage.plugins.web.firstNonBlank
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.provider.Property
import org.gradle.api.tasks.TaskProvider
import org.gradle.kotlin.dsl.configure
import org.gradle.kotlin.dsl.create
import org.gradle.kotlin.dsl.register
import org.jetbrains.kotlin.gradle.dsl.KotlinMultiplatformExtension

/** What `sage.js.app` needs to know about the browser app. Set it in the `sageJsApp` block. */
abstract class SageJsAppExtension {
    /** The bundle's file name, e.g. `app.js`. */
    abstract val outputFileName: Property<String>

    /** The package of the generated `WebBuildInfo` object. */
    abstract val buildInfoPackage: Property<String>

    /**
     * Prefix of the environment variables that override the build info: `<prefix>_VERSION`,
     * `<prefix>_VERSION_CODE`, `<prefix>_BRANCH`, `<prefix>_COMMIT` and `<prefix>_TIME_MS`. They are
     * for builds without `.git`, such as a container build whose context leaves it out.
     */
    abstract val overrideEnvironmentPrefix: Property<String>

    /**
     * Prefix of the Gradle properties that override the build info: `<prefix>.version`,
     * `<prefix>.versionCode`, `<prefix>.branch`, `<prefix>.commit` and `<prefix>.timeMs`. The
     * environment variable wins when both are set.
     */
    abstract val overridePropertyPrefix: Property<String>

    /** What the build info says when neither an override nor git supplies it. */
    abstract val fallbackVersionName: Property<String>
    abstract val fallbackVersionCode: Property<Int>
    abstract val fallbackBranch: Property<String>
    abstract val fallbackCommit: Property<String>
}

/**
 * The module of a browser (Kotlin/JS) application: the multiplatform plugin with one browser
 * executable target, ktlint and detekt over `jsMain`, the generated `WebBuildInfo` object, and the
 * bundle exposed as a variant that `sage.server.web` consumes. The module's Kotlin/JS environment
 * is pinned to the system Node rather than a downloaded one.
 *
 * The raw multiplatform plugin is applied, not `sage.kmp`: that convention adds JVM and Android
 * targets a single-target executable does not want. Compose, DI and serialization plugins stay in
 * the module, as do the dependencies, webpack configuration and npm packages.
 *
 * The module must only be part of the build when `-Psage.js=true` is set (include it from settings
 * under that condition), and the build's root applies `gradle/js-toolchain.gradle.kts`.
 */
class SageJsAppPlugin : Plugin<Project> {
    override fun apply(target: Project) {
        with(target) {
            val app = extensions.create<SageJsAppExtension>("sageJsApp")
            app.overrideEnvironmentPrefix.convention("SAGE_WEB_BUILD")
            app.overridePropertyPrefix.convention("sage.web.build")
            app.fallbackVersionName.convention(AppVersion.FALLBACK.name)
            app.fallbackVersionCode.convention(AppVersion.FALLBACK.code)
            app.fallbackBranch.convention("unknown")
            app.fallbackCommit.convention("unknown")

            useSystemNode()
            pluginManager.apply("org.jetbrains.kotlin.multiplatform")
            configureKtlint()
            pluginManager.apply("io.gitlab.arturbosch.detekt")
            extensions.configure<DetektExtension> {
                config.setFrom("${rootDir.absolutePath}/detekt-config.yml")
                source.setFrom(files("src/jsMain/kotlin"))
            }

            val generateWebBuildInfo = registerGenerateWebBuildInfo(app)

            extensions.configure<KotlinMultiplatformExtension> {
                js {
                    browser {
                        commonWebpackConfig {
                            outputFileName = app.outputFileName.get()
                        }
                    }
                    binaries.executable()
                }

                sourceSets.named("jsMain") {
                    kotlin.srcDir(generateWebBuildInfo)
                }
            }

            exposeBundle(SageWebBundle.PRODUCTION)
            exposeBundle(SageWebBundle.DEVELOPMENT)
        }
    }

    private fun Project.registerGenerateWebBuildInfo(app: SageJsAppExtension): TaskProvider<GenerateWebBuildInfo> {
        val projectPath = path
        return tasks.register<GenerateWebBuildInfo>("generateWebBuildInfo") {
            description = "Generates WebBuildInfo.kt from overrides, or the latest git tag and branch/commit/time, for AppInfo."
            group = "build"
            packageName.set(app.buildInfoPackage)
            taskPath.set("$projectPath:generateWebBuildInfo")
            repositoryRoot.set(isolated.rootProject.projectDirectory)
            outputDirectory.set(layout.buildDirectory.dir("generated/webBuildInfo"))

            fun override(environment: String, property: String) = firstNonBlank(
                providers.environmentVariable(app.overrideEnvironmentPrefix.map { "${it}_$environment" }),
                providers.gradleProperty(app.overridePropertyPrefix.map { "$it.$property" }),
            )
            versionNameOverride.set(override("VERSION", "version"))
            versionCodeOverride.set(override("VERSION_CODE", "versionCode"))
            branchOverride.set(override("BRANCH", "branch"))
            commitOverride.set(override("COMMIT", "commit"))
            timeMsOverride.set(override("TIME_MS", "timeMs"))
            // The same tag-derived version as Android and desktop, with the web platform digit.
            tagVersion.set(appVersionSource(AppPlatform.Web))

            fallbackVersionName.set(app.fallbackVersionName)
            fallbackVersionCode.set(app.fallbackVersionCode)
            fallbackBranch.set(app.fallbackBranch)
            fallbackCommit.set(app.fallbackCommit)
        }
    }

    /** A consumable variant holding the distribution of [flavour], built by the Kotlin/JS distribution task. */
    private fun Project.exposeBundle(flavour: String) {
        configurations.consumable(SageWebBundle.elementsName(flavour)) {
            description = "The $flavour web bundle of this browser app."
            attributes {
                attribute(org.gradle.api.attributes.Usage.USAGE_ATTRIBUTE, SageWebBundle.usage(this@exposeBundle))
                attribute(SageWebBundle.FLAVOUR, flavour)
            }
            outgoing.artifact(layout.buildDirectory.dir(SageWebBundle.distributionDirectory(flavour))) {
                type = "directory"
                builtBy(SageWebBundle.distributionTask(flavour))
            }
        }
    }
}

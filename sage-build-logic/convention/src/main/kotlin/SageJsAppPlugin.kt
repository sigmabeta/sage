import io.gitlab.arturbosch.detekt.extensions.DetektExtension
import net.sigmabeta.sage.plugins.buildinfo.BuildInfoSettings
import net.sigmabeta.sage.plugins.buildinfo.defaults
import net.sigmabeta.sage.plugins.buildinfo.registerGenerateBuildInfo
import net.sigmabeta.sage.plugins.components.configureKotlinWarningsAsErrors
import net.sigmabeta.sage.plugins.components.configureKtlint
import net.sigmabeta.sage.plugins.components.useSystemNode
import net.sigmabeta.sage.plugins.versioning.AppPlatform
import net.sigmabeta.sage.plugins.web.GenerateWebBuildInfo
import net.sigmabeta.sage.plugins.web.SageWebBundle
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.provider.Property
import org.gradle.api.tasks.TaskProvider
import org.gradle.kotlin.dsl.configure
import org.gradle.kotlin.dsl.create
import org.jetbrains.kotlin.gradle.dsl.KotlinMultiplatformExtension

/**
 * What `sage.js.app` needs to know about the browser app. Set it in the `sageJsApp` block. The build info settings
 * ([BuildInfoSettings]) default to the override prefixes `SAGE_WEB_BUILD` and `sage.web.build`.
 */
abstract class SageJsAppExtension : BuildInfoSettings {
    /** The bundle's file name, e.g. `app.js`. */
    abstract val outputFileName: Property<String>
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
            app.defaults(environmentPrefix = "SAGE_WEB_BUILD", propertyPrefix = "sage.web.build")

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
                configureKotlinWarningsAsErrors(this)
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

    private fun Project.registerGenerateWebBuildInfo(app: SageJsAppExtension): TaskProvider<GenerateWebBuildInfo> =
        registerGenerateBuildInfo("generateWebBuildInfo", GenerateWebBuildInfo::class.java, app, AppPlatform.Web, "webBuildInfo") {
            description = "Generates WebBuildInfo.kt from overrides, or the latest git tag and branch/commit/time, for AppInfo."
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

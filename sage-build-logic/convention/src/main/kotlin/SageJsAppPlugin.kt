import dev.detekt.gradle.extensions.DetektExtension
import net.sigmabeta.sage.plugins.buildinfo.BuildInfoSettings
import net.sigmabeta.sage.plugins.buildinfo.defaults
import net.sigmabeta.sage.plugins.buildinfo.registerGenerateBuildInfo
import net.sigmabeta.sage.plugins.components.configureDetektReports
import net.sigmabeta.sage.plugins.components.configureKotlinWarningsAsErrors
import net.sigmabeta.sage.plugins.components.configureKtlint
import net.sigmabeta.sage.plugins.components.useSystemNode
import net.sigmabeta.sage.plugins.telemetry.TelemetryEndpointSettings
import net.sigmabeta.sage.plugins.versioning.AppPlatform
import net.sigmabeta.sage.plugins.web.CheckWebIndexHtml
import net.sigmabeta.sage.plugins.web.GenerateWebBuildInfo
import net.sigmabeta.sage.plugins.web.SageWebBundle
import net.sigmabeta.sage.plugins.web.StageWebpackConfig
import net.sigmabeta.sage.plugins.web.WEB_BUILD_INFO_SCRIPT
import net.sigmabeta.sage.plugins.web.WEB_TELEMETRY_SCRIPT
import net.sigmabeta.sage.plugins.web.WEBPACK_MINIFIER_SNIPPET
import net.sigmabeta.sage.plugins.web.configureTelemetryScript
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Copy
import org.gradle.api.tasks.Sync
import org.gradle.api.tasks.TaskProvider
import org.gradle.kotlin.dsl.configure
import org.gradle.kotlin.dsl.create
import org.jetbrains.kotlin.gradle.dsl.KotlinMultiplatformExtension
import org.jetbrains.kotlin.gradle.targets.js.webpack.KotlinWebpack
import java.io.File

/**
 * What `sage.js.app` needs to know about the browser app. Set it in the `sageJsApp` block. The build info settings
 * ([BuildInfoSettings]) default to the override prefixes `SAGE_WEB_BUILD` and `sage.web.build`. With
 * `telemetryEndpoint` the bundle carries a `telemetry-config.js` ([TelemetryEndpointSettings]).
 */
abstract class SageJsAppExtension :
    BuildInfoSettings,
    TelemetryEndpointSettings {
    /** The bundle's file name, e.g. `app.js`. */
    abstract val outputFileName: Property<String>
}

/**
 * The module of a browser (Kotlin/JS) application: the multiplatform plugin with one browser
 * executable target, ktlint and detekt over `jsMain`, the generated `WebBuildInfo` object, and the
 * bundle exposed as a variant that `sage.server.web` consumes. The module's Kotlin/JS environment
 * is pinned to the system Node rather than a downloaded one.
 *
 * `WebBuildInfo` holds no build identity: it reads it at runtime from `build-info.js`, which joins
 * the distributions (and the dev server) after the bundle is built, so the compile and webpack tasks
 * stay cacheable across commits. The app's `index.html` must load `build-info.js` before the
 * bundle; `checkWebIndexHtml` fails the distribution and `check` when it does not. With
 * `sageJsApp { telemetryEndpoint = true }` the same goes for `telemetry-config.js`.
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
            app.telemetryEndpoint.convention(false)

            useSystemNode()
            pluginManager.apply("org.jetbrains.kotlin.multiplatform")
            configureKtlint()
            pluginManager.apply("dev.detekt")
            extensions.configure<DetektExtension> {
                config.setFrom("${rootDir.absolutePath}/detekt-config.yml")
                source.setFrom(files("src/jsMain/kotlin"))
            }
            configureDetektReports()

            val generateWebBuildInfo = registerGenerateWebBuildInfo(app)
            val buildInfoScript = generateWebBuildInfo.flatMap { it.scriptDirectory }
            val checkIndexHtml = registerCheckWebIndexHtml(app)

            extensions.configure<KotlinMultiplatformExtension> {
                configureKotlinWarningsAsErrors(this)
                js {
                    browser {
                        commonWebpackConfig {
                            outputFileName = app.outputFileName.get()
                        }
                        // The dev server serves build-info.js from its own directory, as the distribution does.
                        runTask {
                            dependsOn(generateWebBuildInfo, checkIndexHtml)
                            // Captures only the task and a Provider, never the project: configuration-cache safe.
                            doFirst {
                                val devServer = devServerProperty.orNull
                                    ?: error("$name has no devServer configuration, so $WEB_BUILD_INFO_SCRIPT would not be served.")
                                devServer.static(buildInfoScript.get().asFile.absolutePath)
                            }
                        }
                    }
                    binaries.executable()
                }

                sourceSets.named("jsMain") {
                    // Only the identity-free Kotlin source: build-info.js is not a resource (see GenerateWebBuildInfo).
                    kotlin.srcDir(generateWebBuildInfo.flatMap { it.outputDirectory })
                }
            }

            // build-info.js joins the distribution next to index.html, after the bundle is built, so no task that
            // compiles or bundles the app reads it.
            val distributions = SageWebBundle.FLAVOURS.map(SageWebBundle::distributionTask).toSet()
            tasks.named { it in distributions }.configureEach {
                (this as Sync).from(buildInfoScript)
                dependsOn(checkIndexHtml)
            }
            tasks.named("check") { dependsOn(checkIndexHtml) }
            // A page that cannot load build-info.js fails before the slow bundle, not after it. Only ordering: the
            // check's marker is not an input of webpack.
            tasks.named { it in WEBPACK_TASKS }.configureEach { dependsOn(checkIndexHtml) }

            configureWebpackProductionMinifier()
            configureTelemetryScript(app.telemetryEndpoint)

            exposeBundle(SageWebBundle.PRODUCTION)
            exposeBundle(SageWebBundle.DEVELOPMENT)
        }
    }

    private fun Project.registerGenerateWebBuildInfo(app: SageJsAppExtension): TaskProvider<GenerateWebBuildInfo> =
        registerGenerateBuildInfo("generateWebBuildInfo", GenerateWebBuildInfo::class.java, app, AppPlatform.Web, "webBuildInfo") {
            description = "Generates WebBuildInfo.kt, which reads the build identity at runtime, and build-info.js, " +
                "which holds it: from overrides, or the latest git tag and branch/commit/time."
            scriptDirectory.set(layout.buildDirectory.dir("generated/webBuildInfoScript"))
        }

    private fun Project.registerCheckWebIndexHtml(app: SageJsAppExtension): TaskProvider<CheckWebIndexHtml> =
        tasks.register("checkWebIndexHtml", CheckWebIndexHtml::class.java) {
            group = "verification"
            description = "Checks that index.html loads the generated scripts before the app bundle."
            val processedResources = tasks.named("jsProcessResources", Copy::class.java).map { it.destinationDir }
            indexHtml.from(processedResources.map { File(it, "index.html") })
            appBuildInfoScript.from(processedResources.map { File(it, WEB_BUILD_INFO_SCRIPT) })
            telemetryEndpoint.set(app.telemetryEndpoint)
            appTelemetryScript.from(processedResources.map { File(it, WEB_TELEMETRY_SCRIPT) })
            bundleFileName.set(app.outputFileName)
            marker.set(layout.buildDirectory.file("checkWebIndexHtml/ok"))
        }

    /**
     * Stages the app's own `webpack.config.d` files after SAGE's production terser snippet, and points the
     * production webpack task at the staged directory.
     *
     * Kotlin/JS takes one config directory and appends the app's `webpack.config.d` files last. So the snippet
     * cannot be added through them (that would write into the app's source tree) and the directory cannot simply
     * be replaced (the app's files would be lost): [StageWebpackConfig] merges both outside the source tree, with
     * the snippet's `00-` name sorting first. The snippet is a task input so a SAGE change to it invalidates the
     * cached bundle; the app's files are already an input of the webpack task.
     */
    private fun Project.configureWebpackProductionMinifier() {
        val stagedDirectory = layout.buildDirectory.dir("generated/webpackConfig.d")
        val stage = tasks.register("stageWebpackConfig", StageWebpackConfig::class.java) {
            group = "build"
            description = "Stages SAGE's production terser snippet before the app's own webpack.config.d files."
            appConfigs.from(fileTree(projectDir.resolve("webpack.config.d")) { include("*.js") })
            outputDirectory.set(stagedDirectory)
        }
        tasks.named(WEBPACK_PRODUCTION_TASK, KotlinWebpack::class.java) {
            dependsOn(stage)
            inputs.property("sage.webpack.productionMinifier", WEBPACK_MINIFIER_SNIPPET)
            webpackConfigApplier {
                configDirectory = stagedDirectory.get().asFile
            }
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

/** The Kotlin/JS webpack tasks that bundle the app, one per binary mode. */
private val WEBPACK_TASKS = setOf(WEBPACK_PRODUCTION_TASK, "jsBrowserDevelopmentWebpack")

/** The webpack task that builds the production bundle, whose terser step gets SAGE's fast compress options. */
private const val WEBPACK_PRODUCTION_TASK = "jsBrowserProductionWebpack"

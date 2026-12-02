import net.sigmabeta.sage.plugins.web.SageWebBundle
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.artifacts.Configuration
import org.gradle.api.attributes.Usage
import org.gradle.api.plugins.JavaPluginExtension
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Copy
import org.gradle.kotlin.dsl.create
import org.gradle.kotlin.dsl.getByType
import org.gradle.kotlin.dsl.register

/** What `sage.server.web` needs to know about the browser app and when to bundle it. Set it in the `sageServerWeb` block. */
abstract class SageServerWebExtension {
    /** The path of the browser app project. */
    abstract val jsProject: Property<String>

    /** Whether the build includes the browser app. Defaults to the `sage.js` Gradle property. */
    abstract val jsEnabled: Property<Boolean>

    /**
     * The name of a Gradle property that opts in to bundling for `run`. Leave it unset to bundle the
     * development bundle whenever `run` is requested; set it for a server that is API-only by default
     * and hosts the bundle only when asked.
     */
    abstract val runBundleProperty: Property<String>

    /**
     * With [runBundleProperty], the name of a Gradle property that selects the production bundle for
     * that opted-in copy. Without it the opted-in copy is the development bundle.
     */
    abstract val runProductionBundleProperty: Property<String>
}

/**
 * Puts the browser app's bundle into a server's static resources (`generated/static/static`, which
 * is a resource directory of the server).
 *
 * - `installProductionJsBundle` copies the production bundle, and `installDist`, `distZip` and
 *   `distTar` depend on it. Without `-Psage.js=true` there is no bundle: the task copies nothing, and
 *   carries an error as its first action that Gradle never runs, because a `Copy` with no source is
 *   skipped as NO-SOURCE. The guard was inert in the builds this was extracted from, and stays so.
 * - `copyJsBundle` copies the development bundle for `run`, or, with `runBundleProperty`, for a `run`
 *   that has opted in. It is part of `processResources` either way, and is empty unless wanted.
 *
 * The bundle reaches the server as a resolved variant of the browser app (see [SageWebBundle]), so
 * the server holds no reference to the app's tasks or build directory. Apply it after `sage.jvm` (or
 * any plugin that brings the Java and `application` plugins); order does not otherwise matter.
 */
class SageServerWebPlugin : Plugin<Project> {
    override fun apply(target: Project) {
        with(target) {
            val web = extensions.create<SageServerWebExtension>("sageServerWeb")
            web.jsProject.convention(":apps:js")
            web.jsEnabled.convention(
                providers.gradleProperty("sage.js").map { it.toBoolean() }.orElse(false),
            )

            val bundles = listOf(SageWebBundle.PRODUCTION, SageWebBundle.DEVELOPMENT).associateWith { flavour ->
                bundleClasspath(flavour, web)
            }

            val staticDirectory = layout.buildDirectory.dir("generated/static")
            val staticTarget = layout.buildDirectory.dir("generated/static/static")

            val copyJsBundle = tasks.register<Copy>("copyJsBundle") {
                group = "build"
                into(staticTarget)
                configureCopyJsBundle(web, bundles)
            }

            val installProductionJsBundle = tasks.register<Copy>("installProductionJsBundle") {
                group = "build"
                into(staticTarget)
                if (web.jsEnabled.get()) {
                    description = "Copies the production browser app bundle into the server's static resources."
                    from(bundles.getValue(SageWebBundle.PRODUCTION))
                } else {
                    description = "Copies nothing without -Psage.js=true: a shippable server needs the web bundle."
                    doFirst {
                        error(
                            "Cannot assemble a shippable server distribution without the web bundle. " +
                                "Re-run with -Psage.js=true (the browser app is gated behind that flag).",
                        )
                    }
                }
            }

            pluginManager.withPlugin("java") {
                extensions.getByType<JavaPluginExtension>().sourceSets.named("main") {
                    resources.srcDir(staticDirectory)
                }
                tasks.named("processResources") {
                    dependsOn(copyJsBundle)
                    // Both copies write the same directory; Gradle wants the relationship declared.
                    // mustRunAfter orders them without forcing the production copy into `run`.
                    mustRunAfter(installProductionJsBundle)
                }
            }

            pluginManager.withPlugin("application") {
                listOf("installDist", "distZip", "distTar").forEach { taskName ->
                    tasks.named(taskName) {
                        dependsOn(installProductionJsBundle)
                    }
                }
            }
        }
    }

    /** A resolvable configuration that resolves the bundle of [flavour] from the browser app project. */
    private fun Project.bundleClasspath(flavour: String, web: SageServerWebExtension): Configuration {
        val classpath = configurations.resolvable(SageWebBundle.classpathName(flavour)) {
            description = "The $flavour web bundle of the browser app."
            attributes {
                attribute(Usage.USAGE_ATTRIBUTE, SageWebBundle.usage(this@bundleClasspath))
                attribute(SageWebBundle.FLAVOUR, flavour)
            }
        }.get()
        // A provider, so the path can be set after the plugin is applied, and absent without the
        // browser app: the project does not exist then.
        dependencies.addProvider(
            classpath.name,
            web.jsEnabled.flatMap { enabled ->
                if (enabled) web.jsProject.map { dependencies.project(mapOf("path" to it)) } else providers.provider { null }
            },
        )
        return classpath
    }

    private fun Copy.configureCopyJsBundle(web: SageServerWebExtension, bundles: Map<String, Configuration>) {
        val project = project
        val optIn = web.runBundleProperty
        if (!optIn.isPresent) {
            description = "Copies the browser app's development bundle into the server's static resources (run only)."
            val runTask = "${project.path}:run"
            val runRequested = project.gradle.startParameter.taskNames.any { it == runTask || it.endsWith(runTask) }
            if (web.jsEnabled.get() && runRequested) {
                from(bundles.getValue(SageWebBundle.DEVELOPMENT))
            }
            return
        }

        description = "Copies the browser app's web bundle into the server's static resources " +
            "(opt-in via -P${optIn.get()})."
        val enabled = project.providers.gradleProperty(optIn.get()).map { it.toBoolean() }.orElse(false)
        val production = web.runProductionBundleProperty.flatMap { name ->
            project.providers.gradleProperty(name).map { it.toBoolean() }
        }.orElse(false)
        if (enabled.get() && web.jsEnabled.get()) {
            val flavour = if (production.get()) SageWebBundle.PRODUCTION else SageWebBundle.DEVELOPMENT
            from(bundles.getValue(flavour))
        }
        // Skip-condition via a Provider rather than a captured Boolean: the configuration cache
        // rejects closures over script-local primitives, but Providers are cache-safe.
        onlyIf("${optIn.get()} is true") { enabled.get() }
    }
}

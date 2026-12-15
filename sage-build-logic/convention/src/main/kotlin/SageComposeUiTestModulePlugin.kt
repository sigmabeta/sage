import com.android.build.api.dsl.KotlinMultiplatformAndroidDeviceTestCompilation
import com.android.build.api.dsl.KotlinMultiplatformAndroidLibraryExtension
import com.android.build.api.dsl.KotlinMultiplatformAndroidLibraryTarget
import net.sigmabeta.sage.plugins.components.configureComposeCompiler
import net.sigmabeta.sage.plugins.components.dexSafeDeviceTestNames
import net.sigmabeta.sage.plugins.components.libs
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.plugins.ExtensionAware
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.Optional
import org.gradle.api.tasks.testing.Test
import org.gradle.kotlin.dsl.configure
import org.gradle.kotlin.dsl.create
import org.gradle.kotlin.dsl.named
import org.gradle.kotlin.dsl.newInstance
import org.gradle.process.CommandLineArgumentProvider
import org.jetbrains.compose.ComposePlugin
import org.jetbrains.kotlin.gradle.dsl.KotlinMultiplatformExtension

/**
 * Convention plugin for a UI-test module that drives the real Compose UI via `runComposeUiTest`
 * on TWO targets from one set of specs: the JVM desktop host (`jvmTest`) and a real Android device
 * (`androidDeviceTest`, instrumented). Apply alongside `sage.kmp`:
 *
 *     plugins {
 *         alias(libs.plugins.sage.kmp)
 *         alias(libs.plugins.sage.compose.uitest)
 *     }
 *
 * What it wires:
 *  - The Compose compiler + JetBrains Compose Gradle plugins (the latter is what exposes
 *    `compose.desktop.currentOs`); the Compose test and Material 3 libraries come from the catalog.
 *  - The on-device test component (`withDeviceTest`), so the Android half runs instrumented — where
 *    `runComposeUiTest` has a real framework — rather than `androidHostTest` (which lacks one) or
 *    Robolectric.
 *  - The specs live in the JVM unit-test tree's own `src/jvmTest/kotlin` (its canonical dir, so the
 *    IDE marks it a test source root and gives run gutters), and the on-device tree MIRRORS them:
 *    `androidDeviceTest` adds `src/jvmTest/kotlin` as a srcDir. The two trees can't `dependsOn` each
 *    other (KMP forbids it across the unit-test / instrumented-test trees), so the instrumented tree
 *    re-declares the same compose-test + instrumentation deps rather than inheriting them. The dir
 *    is kept off `androidHostTest` on purpose (no Android framework there → runComposeUiTest NPEs).
 *  - Android resources, without which the device-test component has nowhere to put Compose
 *    resources (see [enableAndroidResources]).
 *  - Names DEX can hold below API 30: the specs' backticked names (spaces, commas, apostrophes)
 *    are rewritten in the device-test classes only, so the test APK dexes at the library's
 *    minSdk and runs on any device the library supports (see [dexSafeDeviceTestNames]). On a
 *    device, a test reports with those characters as `_`.
 *  - What the run-time half (`:testing:uitest-harness`) reads: where failure artifacts go on the
 *    desktop (`build/uitest-failures`), and the optional action delay and scene viewport, on both
 *    targets. See [SageComposeUiTestExtension] for an app that already has its own names for those
 *    properties.
 *
 * The app-specific harness deps (the DI graph's feature modules + fakes) stay in the module build.
 */
class SageComposeUiTestModulePlugin : Plugin<Project> {
    override fun apply(target: Project) {
        with(target) {
            with(pluginManager) {
                apply("org.jetbrains.kotlin.plugin.compose")
                apply("org.jetbrains.compose")
            }

            configureComposeCompiler()
            enableAndroidResources()
            dexSafeDeviceTestNames()

            // The compose dependency notations as plugin code sees them (the build-script `compose`
            // accessor isn't available here). Only the per-OS desktop artifact comes from here: the
            // plugin deprecated its library accessors in favour of plain coordinates.
            val compose = ComposePlugin.Dependencies(this)
            val uiTest = libs.findLibrary("jetbrains-compose-ui-test").get()
            val material3 = libs.findLibrary("jetbrains-compose-material3").get()

            extensions.configure<KotlinMultiplatformExtension> {
                (this as ExtensionAware).extensions.configure(
                    KotlinMultiplatformAndroidLibraryExtension::class.java,
                ) {
                    withDeviceTest {
                        instrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
                    }
                }

                sourceSets.apply {
                    // runComposeUiTest + Compose UI, multiplatform. In commonTest so jvmTest (the
                    // unit-test tree) inherits it; the instrumented tree re-declares below.
                    getByName("commonTest").dependencies {
                        implementation(uiTest)
                        implementation(material3)
                    }

                    getByName("jvmTest").dependencies {
                        // Per-OS Skia native — the desktop backend renders onto. The specs live in
                        // this source set's canonical src/jvmTest/kotlin (no srcDir needed).
                        implementation(compose.desktop.currentOs)
                    }

                    getByName("androidDeviceTest").apply {
                        // Mirror the desktop unit-test specs onto the device (can't dependsOn across
                        // trees, so compile the same files here).
                        kotlin.srcDir("src/jvmTest/kotlin")
                        dependencies {
                            implementation(uiTest)
                            implementation(material3)
                            implementation(kotlin("test"))
                            // The empty host Activity the on-device Compose test renders into.
                            implementation(libs.findLibrary("androidx-compose-ui-testing-manifest").get())
                            // AndroidJUnitRunner + the instrumentation registry the device tests use.
                            implementation(libs.findLibrary("androidx-test-runner").get())
                            implementation(libs.findLibrary("androidx-test-ext-junit").get())
                        }
                    }
                }
            }

            val arguments = objects.newInstance<SageUiTestArguments>()
            arguments.artifactDir.convention(layout.buildDirectory.dir("uitest-failures"))
            tasks.named<Test>("jvmTest") {
                jvmArgumentProviders.add(arguments)
            }

            extensions.create<SageComposeUiTestExtension>("sageComposeUiTest", target, arguments).readProperties(null)
        }
    }
}

/**
 * What a UI-test module says about itself, as `sageComposeUiTest { }`.
 *
 * `-Psage.uitest.actionDelayMs=1500` inserts a real pause before each action and before a test
 * ends, so that a run can be watched. `-Psage.uitest.viewport=1080x2400@2.625` gives the desktop
 * scene a phone's size and density, in pixels and density. Both reach the desktop tests as system
 * properties and the device tests, which run in their own process, as instrumentation arguments.
 */
abstract class SageComposeUiTestExtension(
    private val project: Project,
    private val arguments: SageUiTestArguments,
) {
    /**
     * Also accepts the delay and viewport as `<prefix>.actionDelayMs` and `<prefix>.viewport`, for
     * an app whose scripts or habits use names of its own. SAGE's names win when both are set.
     *
     * A function rather than a property because AGP reads instrumentation arguments as a plain map
     * while the build script runs, so this passes the values on at once instead of in `afterEvaluate`.
     */
    fun propertyPrefix(prefix: String) = readProperties(prefix)

    internal fun readProperties(aliasPrefix: String?) {
        // Gradle properties only: findProperty also walks the parent projects, which isolated projects forbids.
        val read = { name: String -> project.providers.gradleProperty(name).orNull }
        val instrumentation = uiTestInstrumentationArguments(aliasPrefix, read)
        instrumentation[ACTION_DELAY_KEY]?.let { arguments.actionDelayMs.set(it) }
        instrumentation[VIEWPORT_KEY]?.let { arguments.viewport.set(it) }
        if (instrumentation.isEmpty()) return
        project.extensions.configure<KotlinMultiplatformExtension> {
            targets.withType(KotlinMultiplatformAndroidLibraryTarget::class.java).configureEach {
                compilations.withType(KotlinMultiplatformAndroidDeviceTestCompilation::class.java).configureEach {
                    instrumentationRunnerArguments.putAll(instrumentation)
                }
            }
        }
    }
}

/**
 * The desktop test JVM's arguments. A provider with declared inputs rather than `systemProperty`,
 * which would make the checkout's absolute path part of every UI-test module's build cache key.
 */
abstract class SageUiTestArguments : CommandLineArgumentProvider {
    @get:Internal
    abstract val artifactDir: DirectoryProperty

    @get:Input
    @get:Optional
    abstract val actionDelayMs: Property<String>

    @get:Input
    @get:Optional
    abstract val viewport: Property<String>

    override fun asArguments(): List<String> = listOfNotNull(
        "-D$ARTIFACT_DIR_KEY=${artifactDir.get().asFile.absolutePath}",
        actionDelayMs.orNull?.let { "-D$ACTION_DELAY_KEY=$it" },
        viewport.orNull?.let { "-D$VIEWPORT_KEY=$it" },
    )
}

/** The action delay from Gradle properties: SAGE's name first, then the app's own; blank counts as unset. */
internal fun uiTestActionDelay(aliasPrefix: String?, read: (String) -> String?): String? =
    uiTestGradleValue(aliasPrefix, "actionDelayMs", read)

/** The scene viewport from Gradle properties: SAGE's name first, then the app's own; blank counts as unset. */
internal fun uiTestViewport(aliasPrefix: String?, read: (String) -> String?): String? =
    uiTestGradleValue(aliasPrefix, "viewport", read)

/** The values that reach the device tests as instrumentation arguments. */
internal fun uiTestInstrumentationArguments(aliasPrefix: String?, read: (String) -> String?): Map<String, String> =
    buildMap {
        uiTestActionDelay(aliasPrefix, read)?.let { put(ACTION_DELAY_KEY, it) }
        uiTestViewport(aliasPrefix, read)?.let { put(VIEWPORT_KEY, it) }
    }

private fun uiTestGradleValue(aliasPrefix: String?, name: String, read: (String) -> String?): String? =
    listOfNotNull(PROPERTY_PREFIX, aliasPrefix)
        .firstNotNullOfOrNull { prefix -> read("$prefix.$name")?.takeIf(String::isNotBlank) }

private const val PROPERTY_PREFIX = "sage.uitest"

// Read by :testing:uitest-harness, which must agree on both names.
private const val ARTIFACT_DIR_KEY = "$PROPERTY_PREFIX.artifactDir"
private const val ACTION_DELAY_KEY = "$PROPERTY_PREFIX.actionDelayMs"
private const val VIEWPORT_KEY = "$PROPERTY_PREFIX.viewport"

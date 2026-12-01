import com.android.build.api.dsl.KotlinMultiplatformAndroidLibraryExtension
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.plugins.ExtensionAware
import org.gradle.api.provider.Property
import org.gradle.api.tasks.bundling.Jar
import org.gradle.kotlin.dsl.configure
import org.gradle.kotlin.dsl.register
import org.jetbrains.compose.ComposeExtension
import org.jetbrains.compose.resources.ResourcesExtension
import org.jetbrains.kotlin.gradle.dsl.KotlinMultiplatformExtension

/**
 * The name of the consumable configuration through which a resource module hands its Compose
 * resources to screenshot modules. [SageScreenshotExtension.resources] consumes it.
 */
internal const val SAGE_COMPOSE_RESOURCES_ELEMENTS = "composeResourcesElements"

/**
 * What a resource module says about itself, as `sageComposeResources { }`.
 */
abstract class SageComposeResourcesExtension(private val project: Project) {
    internal abstract val packageName: Property<String>

    /**
     * The package of the generated `Res` class, which is also the directory the resources are
     * packaged under (`composeResources/<package>/...`). Call it once, with the package the module
     * already generates: changing it moves the generated classes and every packaged resource path.
     *
     * A function rather than a property because the Compose plugin reads its package setting as a
     * plain string while the build script runs, so this passes it on at once instead of in
     * `afterEvaluate`.
     */
    fun resourcePackage(value: String) {
        packageName.set(value)
        project.extensions.configure<ComposeExtension> {
            (this as ExtensionAware).extensions.configure<ResourcesExtension>("resources") {
                packageOfResClass = value
            }
        }
    }
}

/**
 * Convention for a module that holds Compose Multiplatform resources (strings, fonts, images) in
 * `src/commonMain/composeResources`. Apply alongside `sage.kmp`:
 *
 * ```
 * plugins {
 *     alias(libs.plugins.sage.kmp)
 *     alias(libs.plugins.sage.compose.kmp)
 *     alias(libs.plugins.sage.compose.resources)
 * }
 *
 * sageComposeResources {
 *     resourcePackage("com.example.strings.generated.resources")
 * }
 * ```
 *
 * It applies the Compose Multiplatform plugin, makes the generated `Res` class public and always
 * generated in that package, and turns on Android resources for the module (see
 * [enableAndroidResources]). It also exposes a [SAGE_COMPOSE_RESOURCES_ELEMENTS] configuration, a
 * classpath-shaped jar of the module's prepared resources, which `sage.screenshot` modules read
 * through `sageScreenshot { resources(...) }`, because Compose Multiplatform packages an Android
 * module's resources as assets only, off the JVM unit-test classpath.
 *
 * The module still declares its Android namespace and its own dependencies, including
 * `components-resources`, whose scope (`api` or `implementation`) depends on what the module exposes.
 */
class SageComposeResourcesModulePlugin : Plugin<Project> {
    override fun apply(target: Project) {
        with(target) {
            pluginManager.apply("org.jetbrains.compose")

            val extension = extensions.create("sageComposeResources", SageComposeResourcesExtension::class.java, target)

            extensions.configure<ComposeExtension> {
                (this as ExtensionAware).extensions.configure<ResourcesExtension>("resources") {
                    publicResClass = true
                    generateResClass = ResourcesExtension.ResourceClassGeneration.Always
                }
            }

            enableAndroidResources()
            exposeResourcesToTests(extension)
        }
    }

    /**
     * Turns on Android resource and asset processing for the module.
     *
     * AGP 9's `com.android.kotlin.multiplatform.library` ships with it off. While it is off AGP
     * never wires an output directory on the Compose plugin's
     * `copyAndroid<Component>ComposeResourcesToAndroidAssets` tasks, so the resources never reach
     * the AAR or APK and the app fails at runtime with `MissingResourceException` (JetBrains
     * CMP-9547). The same unset directory is what makes `copyAndroidDeviceTestComposeResourcesToAndroidAssets`
     * fail with "Value not set" in a module that has an on-device test component.
     */
    private fun Project.enableAndroidResources() {
        pluginManager.withPlugin("com.android.kotlin.multiplatform.library") {
            extensions.configure<KotlinMultiplatformExtension> {
                (this as ExtensionAware).extensions.configure(KotlinMultiplatformAndroidLibraryExtension::class.java) {
                    androidResources {
                        enable = true
                    }
                }
            }
        }
    }

    private fun Project.exposeResourcesToTests(extension: SageComposeResourcesExtension) {
        val elements = configurations.consumable(SAGE_COMPOSE_RESOURCES_ELEMENTS)
        val jar = tasks.register<Jar>("composeResourcesElementsJar") {
            archiveClassifier.set("compose-resources")
            // Same-module ordering: this task produces the directory read below.
            dependsOn("prepareComposeResourcesTaskForCommonMain")
            val packageName = extension.packageName.orElse(
                provider { error("sageComposeResources { resourcePackage(...) } is not set in $path") },
            )
            from(layout.buildDirectory.dir("generated/compose/resourceGenerator/preparedResources/commonMain/composeResources")) {
                into(packageName.map { "composeResources/$it" })
            }
        }
        artifacts.add(elements.name, jar)
    }
}

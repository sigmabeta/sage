package net.sigmabeta.sage.plugins.components

import com.android.build.api.artifact.SingleArtifact
import com.android.build.api.dsl.TestExtension
import com.android.build.api.variant.BuiltArtifact
import com.android.build.api.variant.BuiltArtifacts
import com.android.build.api.variant.BuiltArtifactsLoader
import com.android.build.api.variant.FilterConfiguration
import com.android.build.api.variant.TestAndroidComponentsExtension
import com.android.build.api.variant.TestVariant
import groovy.json.JsonOutput
import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.Project
import org.gradle.api.file.Directory
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.FileSystemOperations
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.MapProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputDirectory
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.api.tasks.options.Option
import org.gradle.work.DisableCachingByDefault
import java.io.File
import javax.inject.Inject

/** `exportBenchmarkDeviceBundle` for the `benchmark` variant, whose tests `connectedBenchmarkAndroidTest` runs. */
fun exportDeviceBundleTaskName(variantName: String): String =
    "export" + variantName.replaceFirstChar(Char::uppercaseChar) + "DeviceBundle"

/**
 * `sage.android.benchmark`'s `export<Variant>DeviceBundle`: everything needed to install and launch a variant's tests
 * with adb alone, as AGP's `connected<Variant>AndroidTest` would. `device-common.sh` builds it once and then measures
 * each phone from it, so no phone waits for another's Gradle task.
 */
internal fun Project.configureDeviceBundleTask(
    extension: TestExtension,
    components: TestAndroidComponentsExtension,
) {
    components.onVariants { variant ->
        val exported = variant.name
        tasks.register(exportDeviceBundleTaskName(exported), ExportDeviceBundle::class.java) {
            group = "verification"
            description = "Exports the $exported APKs and launch arguments, to run the tests with adb alone."
            appApkDirectory.set(variant.testedApks)
            testApkDirectory.set(variant.artifacts.get(SingleArtifact.APK))
            builtArtifactsLoader.set(variant.artifacts.getBuiltArtifactsLoader())
            testPackage.set(variant.applicationId)
            // The test package itself in a self-instrumenting module, whatever the property's name suggests.
            instrumentationTarget.set(variant.testedApplicationId)
            runner.set(variant.instrumentationRunner)
            runnerArguments.putAll(variant.instrumentationRunnerArguments)
            runnerArguments.putAll(
                providers.gradlePropertiesPrefixedBy(RUNNER_ARGUMENT_PROPERTY_PREFIX).map { properties ->
                    properties.mapKeys { (name, _) -> name.removePrefix(RUNNER_ARGUMENT_PROPERTY_PREFIX) }
                },
            )
            installOptions.set(extension.installation.installOptions.toList())
            unsupported.set(unsupportedByDeviceBundle(extension, variant))
            outputDirectory.convention(layout.buildDirectory.dir("outputs/device-bundle/$exported"))
        }
    }
}

/** What the module configures that AGP would do on the phone and a launch from the bundle would silently leave out. */
private fun Project.unsupportedByDeviceBundle(extension: TestExtension, variant: TestVariant): List<String> = buildList {
    // AGP keeps the value in lower case; the DSL documents it in upper case.
    val execution = extension.testOptions.execution.uppercase()
    if (execution != "HOST") add("testOptions.execution = $execution")
    if (extension.testOptions.animationsDisabled) add("testOptions.animationsDisabled = true")
    if (variant.experimentalProperties.getting(FORCE_AOT_PROPERTY).orNull?.toString().toBoolean()) add(FORCE_AOT_PROPERTY)
    if (configurations.findByName(TEST_UTIL_CONFIGURATION)?.dependencies.orEmpty().isNotEmpty()) {
        add("$TEST_UTIL_CONFIGURATION dependencies")
    }
}

/**
 * Copies a test variant's APKs and the app's to one directory, with `bundle.json` naming the packages, the runner,
 * its arguments and the install options. The directory is replaced as a whole, so it never mixes two builds.
 */
@DisableCachingByDefault(because = "Copies files; not worth caching")
abstract class ExportDeviceBundle : DefaultTask() {
    @get:Inject
    abstract val fileSystemOperations: FileSystemOperations

    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val appApkDirectory: DirectoryProperty

    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val testApkDirectory: DirectoryProperty

    @get:Internal
    abstract val builtArtifactsLoader: Property<BuiltArtifactsLoader>

    @get:Input
    abstract val testPackage: Property<String>

    /** The package the instrumentation runs in, which owns the tests' output directory on the phone. */
    @get:Input
    abstract val instrumentationTarget: Property<String>

    @get:Input
    abstract val runner: Property<String>

    @get:Input
    abstract val runnerArguments: MapProperty<String, String>

    /** The module's extra `adb install` options. */
    @get:Input
    abstract val installOptions: ListProperty<String>

    /** Settings of the module a launch from the bundle can't honour. Any entry fails the export. */
    @get:Input
    abstract val unsupported: ListProperty<String>

    @get:OutputDirectory
    @get:Option(option = "into", description = "The directory to write the bundle to; what it held is deleted.")
    abstract val outputDirectory: DirectoryProperty

    @TaskAction
    fun export() {
        if (unsupported.get().isNotEmpty()) {
            throw GradleException(
                "The tests can't be launched from a bundle as AGP launches them, because the module sets " +
                    "${unsupported.get().joinToString()}. Remove that, or measure with the connected test task.",
            )
        }
        val app = load(appApkDirectory.get())
        val test = load(testApkDirectory.get()).elements.singleOrNull()
            ?: throw GradleException("Expected one test APK in ${testApkDirectory.get().asFile}")

        val output = outputDirectory.get().asFile
        fileSystemOperations.delete { delete(output) }
        val appApks = app.elements.map { apk ->
            val abi = apk.abi()
            val name = "app-${abi ?: UNIVERSAL_ABI_LABEL}.apk"
            copy(apk, output, name)
            mapOf("file" to name, "abi" to abi, "versionCode" to (apk.versionCode ?: 1))
        }
        copy(test, output, TEST_APK_NAME)

        val bundle = mapOf(
            "appPackage" to app.applicationId,
            "appApks" to appApks,
            "testPackage" to testPackage.get(),
            "testApk" to TEST_APK_NAME,
            "instrumentationTarget" to instrumentationTarget.get(),
            "runner" to runner.get(),
            "runnerArguments" to runnerArguments.get().toSortedMap(),
            "installOptions" to installOptions.get(),
        )
        File(output, "bundle.json").writeText(JsonOutput.prettyPrint(JsonOutput.toJson(bundle)) + "\n")
        logger.lifecycle("Exported the device bundle to $output")
    }

    private fun load(directory: Directory): BuiltArtifacts =
        builtArtifactsLoader.get().load(directory)?.takeIf { it.elements.isNotEmpty() }
            ?: throw GradleException("No APK in ${directory.asFile}")

    private fun copy(apk: BuiltArtifact, output: File, name: String) {
        fileSystemOperations.copy {
            from(File(apk.outputFile))
            into(output)
            rename { name }
        }
    }

    private fun BuiltArtifact.abi(): String? =
        filters.firstOrNull { it.filterType == FilterConfiguration.FilterType.ABI }?.identifier
}

private const val TEST_APK_NAME = "test.apk"
private const val RUNNER_ARGUMENT_PROPERTY_PREFIX = "android.testInstrumentationRunnerArguments."
private const val FORCE_AOT_PROPERTY = "android.experimental.force-aot-compilation"
private const val TEST_UTIL_CONFIGURATION = "androidTestUtil"

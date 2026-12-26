package net.sigmabeta.sage.plugins.components

import com.android.build.api.artifact.SingleArtifact
import com.android.build.api.variant.ApplicationAndroidComponentsExtension
import com.android.build.api.variant.ApplicationVariant
import com.android.build.api.variant.BuiltArtifact
import com.android.build.api.variant.BuiltArtifactsLoader
import com.android.build.api.variant.FilterConfiguration
import io.github.reactivecircus.appversioning.tasks.GenerateAppVersionInfo
import net.sigmabeta.sage.plugins.versioning.VersioningMode
import net.sigmabeta.sage.plugins.versioning.generateTaskName
import net.sigmabeta.sage.plugins.versioning.versioningMode
import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.Project
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.FileSystemOperations
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputDirectory
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.Optional
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.work.DisableCachingByDefault
import java.io.File
import java.util.zip.GZIPOutputStream
import javax.inject.Inject

/** The Gradle property that names a release APK's `<prefix>`; defaults to the root project's name. */
const val RELEASE_APK_PREFIX_PROPERTY = "sage.releaseApk.prefix"

/** The ABI label of an APK that isn't split by ABI. */
const val UNIVERSAL_ABI_LABEL = "universal"

/** `collectReleaseApks` for the `release` variant, `collectFreeReleaseApks` for `freeRelease`. */
fun collectReleaseApksTaskName(variantName: String): String =
    "collect" + variantName.replaceFirstChar(Char::uppercaseChar) + "Apks"

/** The ABI an APK was split for, or null when it isn't split by ABI. */
internal fun BuiltArtifact.abiFilter(): String? =
    filters.firstOrNull { it.filterType == FilterConfiguration.FilterType.ABI }?.identifier

/**
 * The ABI label of a built [apk]: its ABI filter's value (`arm64-v8a`, `x86_64`), or [UNIVERSAL_ABI_LABEL] when no
 * ABI filter applies. Other filters (a density split, say) don't name the APK.
 */
fun releaseApkAbiLabel(apk: BuiltArtifact): String = apk.abiFilter() ?: UNIVERSAL_ABI_LABEL

/**
 * `<prefix>-[nightly-]<versionName>-<abi>.apk`, the name a release APK is published under. Only a nightly inserts
 * `nightly` before its version name, which is the date, so its files read `an-app-nightly-261211-universal.apk` and
 * can't be taken for a release's; a release and a dev build keep the plain shape.
 */
fun releaseApkFileName(prefix: String, versionName: String, abi: String, nightly: Boolean = false): String =
    "$prefix-${if (nightly) "nightly-" else ""}$versionName-$abi.apk"

/**
 * `<prefix>-[nightly-]<versionName>-mapping.txt.gz`, the R8 mapping that retraces a crash from that release.
 * [nightly] adds the word exactly as it does in [releaseApkFileName].
 */
fun releaseMappingFileName(prefix: String, versionName: String, nightly: Boolean = false): String =
    "$prefix-${if (nightly) "nightly-" else ""}$versionName-mapping.txt.gz"

/**
 * `sage.android.app`'s `collect<variant>Apks`: copies a release variant's APKs (one per ABI split, or the universal
 * one) to `build/outputs/release-apks/`, named `<prefix>-<versionName>[-<abi>].apk`, and gzips the R8 mapping as
 * `<prefix>-<versionName>-mapping.txt.gz` when the build was minified. A nightly inserts `nightly-` before the date
 * that is its version name (`<prefix>-nightly-<date>-<abi>.apk`), so its files are not mistaken for a release's. CI
 * uploads that directory as the release assets.
 *
 * In a release (`SAGE_RELEASE=true`), the version name is the app-versioning plugin's output (the file its generate
 * task writes), so the task never reads git itself and works with the configuration cache. Otherwise the name is the
 * variant's own: the nightly's `YYMMDD`, or the synthetic `0.0.0-dev` in a dev build. [RELEASE_APK_PREFIX_PROPERTY] overrides the `<prefix>`,
 * which defaults to the root project's name.
 */
internal fun Project.configureCollectReleaseApksTask(extension: ApplicationAndroidComponentsExtension) {
    extension.onVariants(extension.selector().withBuildType(RELEASE_BUILD_TYPE)) { variant ->
        // The app-versioning plugin registered its generate task in an earlier onVariants callback.
        val generateTaskName = generateTaskName(variant.name)
        // Outside a release the variant has a nightly or synthetic version of its own, which names the files, and the
        // plugin's task needn't run.
        val mode = versioningMode()
        val synthetic = mode != VersioningMode.Release
        // Only a nightly adds "nightly" to the names; the version name alone would read as a release date.
        val isNightly = mode is VersioningMode.Nightly
        if (!synthetic && generateTaskName !in project.tasks.names) {
            logger.warn(
                "collect${variant.name.replaceFirstChar(Char::uppercaseChar)}Apks is skipped: " +
                    "the app-versioning plugin did not register $generateTaskName. " +
                    "Apply sage.app.versioning or sage.android.app to the module.",
            )
            return@onVariants
        }

        tasks.register(collectReleaseApksTaskName(variant.name), CollectReleaseApks::class.java) {
            group = "build"
            description = "Collects the ${variant.name} APKs and R8 mapping, named by version and ABI."
            apkDirectory.set(variant.artifacts.get(SingleArtifact.APK))
            builtArtifactsLoader.set(variant.artifacts.getBuiltArtifactsLoader())
            if (synthetic) {
                syntheticVersionName.set(variant.outputs.first().versionName)
            } else {
                val generate = project.tasks.named(generateTaskName, GenerateAppVersionInfo::class.java)
                versionNameFile.set(generate.flatMap { it.versionNameFile })
            }
            prefix.set(providers.gradleProperty(RELEASE_APK_PREFIX_PROPERTY).orElse(isolated.rootProject.name))
            nightly.set(isNightly)
            outputDirectory.set(releaseApkOutputDirectory(variant))
            if (variant.isMinifyEnabled) {
                mappingFile.set(variant.artifacts.get(SingleArtifact.OBFUSCATION_MAPPING_FILE))
            }
        }
    }
}

/** `build/outputs/release-apks` for the plain release variant, a directory per variant when it has a flavour. */
private fun Project.releaseApkOutputDirectory(variant: ApplicationVariant) =
    if (variant.name == RELEASE_BUILD_TYPE) {
        layout.buildDirectory.dir(RELEASE_APKS_DIRECTORY)
    } else {
        layout.buildDirectory.dir("$RELEASE_APKS_DIRECTORY/${variant.name}")
    }

/**
 * Copies a release variant's APKs and R8 mapping to a directory named by the version, so CI can upload them as the
 * release assets without renaming them. A nightly ([nightly]) inserts `nightly-` before its date.
 */
@DisableCachingByDefault(because = "Copies files; not worth caching")
abstract class CollectReleaseApks : DefaultTask() {
    @get:Inject
    abstract val fileSystemOperations: FileSystemOperations

    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val apkDirectory: DirectoryProperty

    @get:Internal
    abstract val builtArtifactsLoader: Property<BuiltArtifactsLoader>

    /** The app-versioning plugin's version name file, with the release switch on; see [syntheticVersionName]. */
    @get:InputFile
    @get:Optional
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val versionNameFile: RegularFileProperty

    /** The variant's own version name (nightly or synthetic), set instead of [versionNameFile] outside a release. */
    @get:Input
    @get:Optional
    abstract val syntheticVersionName: Property<String>

    @get:InputFile
    @get:Optional
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val mappingFile: RegularFileProperty

    @get:Input
    abstract val prefix: Property<String>

    /**
     * Whether this build is a nightly, which inserts `nightly-` before the version name. The mode is fixed when the
     * task is configured, so the naming rule doesn't depend on anything read at execution time.
     */
    @get:Input
    abstract val nightly: Property<Boolean>

    @get:OutputDirectory
    abstract val outputDirectory: DirectoryProperty

    @TaskAction
    fun collect() {
        val versionName = syntheticVersionName.orNull ?: versionNameFile.get().asFile.readText().trim()
        if (versionName.isEmpty()) {
            throw GradleException(
                "No version name in ${versionNameFile.get().asFile}: the app-versioning plugin found no git tag. " +
                    "Build a release from a clone with its tags (in CI, check out with full history and tags).",
            )
        }
        val prefix = prefix.get()
        val isNightly = nightly.get()
        val apks = builtArtifactsLoader.get().load(apkDirectory.get())
            ?: throw GradleException("Cannot read the release APKs in ${apkDirectory.get().asFile}")
        check(apks.elements.isNotEmpty()) {
            "No release APK in ${apkDirectory.get().asFile}: did the release build produce one?"
        }

        val output = outputDirectory.get().asFile
        fileSystemOperations.delete { delete(output) }
        output.mkdirs()

        apks.elements.forEach { apk ->
            val name = releaseApkFileName(prefix, versionName, releaseApkAbiLabel(apk), isNightly)
            fileSystemOperations.copy {
                from(File(apk.outputFile))
                into(output)
                rename { name }
            }
            logger.lifecycle("Collected ${apk.outputFile} -> ${File(output, name)}")
        }

        if (mappingFile.isPresent) {
            val mapping = mappingFile.get().asFile
            if (!mapping.isFile) {
                throw GradleException(
                    "No R8 mapping at $mapping: the release was minified, so its mapping should exist.",
                )
            }
            val name = releaseMappingFileName(prefix, versionName, isNightly)
            GZIPOutputStream(File(output, name).outputStream().buffered()).use { gzip ->
                mapping.inputStream().use { it.copyTo(gzip) }
            }
            logger.lifecycle("Collected $mapping -> ${File(output, name)}")
        }
    }
}

private const val RELEASE_BUILD_TYPE = "release"
private const val RELEASE_APKS_DIRECTORY = "outputs/release-apks"

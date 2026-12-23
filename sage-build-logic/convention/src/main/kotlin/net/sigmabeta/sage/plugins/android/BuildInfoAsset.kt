package net.sigmabeta.sage.plugins.android

import com.android.build.api.variant.ApplicationAndroidComponentsExtension
import net.sigmabeta.sage.plugins.buildinfo.BuildIdentity
import net.sigmabeta.sage.plugins.buildinfo.BuildInfoOverrideSettings
import net.sigmabeta.sage.plugins.buildinfo.ProcessGitReader
import net.sigmabeta.sage.plugins.buildinfo.buildInfoOverride
import net.sigmabeta.sage.plugins.buildinfo.resolveBuildIdentity
import org.gradle.api.DefaultTask
import org.gradle.api.Project
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.provider.Property
import org.gradle.api.provider.Provider
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.Optional
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.TaskAction
import org.gradle.api.tasks.UntrackedTask
import java.io.File

/** The asset an Android app's build identity is packaged as. SAGE's `appinfo` module reads it by this name. */
const val BUILD_INFO_ASSET = "build-info.properties"

/** `generateReleaseBuildInfoAsset` for the `release` variant. */
fun buildInfoAssetTaskName(variantName: String): String =
    "generate" + variantName.replaceFirstChar(Char::uppercaseChar) + "BuildInfoAsset"

/**
 * The text of [BUILD_INFO_ASSET], in `java.util.Properties` format and plain ASCII: byte for byte the same for the
 * same [identity]. An unknown commit time has no line. SAGE's `appinfo` module parses it, so the keys are a contract.
 */
fun renderBuildInfoAsset(identity: BuildIdentity): String = buildString {
    append("branch=").append(propertyValue(identity.branch)).append('\n')
    identity.commitTimeMs?.let { append("commitTimeMs=").append(it).append('\n') }
}

/** [value] escaped for a `java.util.Properties` file, in plain ASCII. */
internal fun propertyValue(value: String): String = buildString {
    value.forEach { char ->
        when {
            char == '\\' -> append("\\\\")
            char in ' '..'~' -> append(char)
            else -> append("\\u%04x".format(char.code))
        }
    }
}

/**
 * Writes [BUILD_INFO_ASSET] for one variant. It runs every time, so a commit made since the last build is reflected;
 * the tasks that package the asset stay up to date when the content is byte-identical.
 */
@UntrackedTask(because = "Reads git, which is not a declared input, and is cheap.")
abstract class GenerateBuildInfoAsset : DefaultTask() {
    /** The directory git is run in. */
    @get:Internal
    abstract val repositoryRoot: DirectoryProperty

    @get:Input
    @get:Optional
    abstract val branchOverride: Property<String>

    @get:Input
    @get:Optional
    abstract val timeMsOverride: Property<String>

    @get:Input
    abstract val fallbackBranch: Property<String>

    /** The generated asset directory; AGP chooses where it is. */
    @get:OutputDirectory
    abstract val outputDirectory: DirectoryProperty

    @TaskAction
    fun generate() {
        val identity = resolveBuildIdentity(
            branchOverride = branchOverride.orNull,
            timeMsOverride = timeMsOverride.orNull,
            git = ProcessGitReader(repositoryRoot.get().asFile),
            fallbackBranch = fallbackBranch.get(),
        )
        File(outputDirectory.get().asFile, BUILD_INFO_ASSET).writeText(renderBuildInfoAsset(identity))
    }
}

/**
 * Adds a generated [BUILD_INFO_ASSET] to every variant when [enabled] is true, and nothing at all otherwise. [enabled]
 * is read when AGP creates the variants, after the module's script. Nothing here reads git or an override while the
 * build configures, so a new commit keeps the configuration cache.
 */
internal fun Project.configureBuildInfoAsset(
    extension: ApplicationAndroidComponentsExtension,
    settings: BuildInfoOverrideSettings,
    enabled: Provider<Boolean>,
) {
    extension.onVariants(extension.selector().all()) { variant ->
        if (!enabled.get()) return@onVariants
        val generate = tasks.register(buildInfoAssetTaskName(variant.name), GenerateBuildInfoAsset::class.java) {
            group = "build"
            description = "Generates the ${variant.name} $BUILD_INFO_ASSET asset from overrides, or git's branch and commit time."
            repositoryRoot.set(isolated.rootProject.projectDirectory)
            branchOverride.set(buildInfoOverride(settings, "BRANCH", "branch"))
            timeMsOverride.set(buildInfoOverride(settings, "TIME_MS", "timeMs"))
            fallbackBranch.set(settings.fallbackBranch)
        }
        variant.sources.assets?.addGeneratedSourceDirectory(generate, GenerateBuildInfoAsset::outputDirectory)
    }
}

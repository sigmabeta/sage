package net.sigmabeta.sage.plugins.buildinfo

import org.gradle.api.DefaultTask
import org.gradle.api.Project
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.Optional
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.TaskAction
import org.gradle.api.tasks.TaskProvider
import org.gradle.api.tasks.UntrackedTask
import java.io.File

/**
 * The file an app's build identity is packaged as: an asset of every Android APK, where SAGE's `appinfo` module reads
 * it by this name, and a file of the Linux desktop packages.
 */
const val BUILD_INFO_FILE = "build-info.properties"

/**
 * The text of [BUILD_INFO_FILE], in `java.util.Properties` format and plain ASCII: byte for byte the same for the same
 * [identity]. An unknown commit time has no line. SAGE's `appinfo` module and other programs parse it, so the keys are
 * a contract.
 */
fun renderBuildInfoFile(identity: BuildIdentity): String = buildString {
    append("branch=").append(propertyValue(identity.branch)).append('\n')
    append("commit=").append(propertyValue(identity.commit)).append('\n')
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
 * Writes [BUILD_INFO_FILE]. It runs every time, so a commit made since the last build is reflected; the tasks that
 * package the file stay up to date when the content is byte-identical.
 */
@UntrackedTask(because = "Reads git, which is not a declared input, and is cheap.")
abstract class GenerateBuildInfoFile : DefaultTask() {
    /** The directory git is run in. */
    @get:Internal
    abstract val repositoryRoot: DirectoryProperty

    @get:Input
    @get:Optional
    abstract val branchOverride: Property<String>

    @get:Input
    @get:Optional
    abstract val commitOverride: Property<String>

    @get:Input
    @get:Optional
    abstract val timeMsOverride: Property<String>

    @get:Input
    abstract val fallbackBranch: Property<String>

    /** The directory that holds nothing but the generated file. */
    @get:OutputDirectory
    abstract val outputDirectory: DirectoryProperty

    @TaskAction
    fun generate() {
        val identity = resolveBuildIdentity(
            branchOverride = branchOverride.orNull,
            commitOverride = commitOverride.orNull,
            timeMsOverride = timeMsOverride.orNull,
            git = ProcessGitReader(repositoryRoot.get().asFile),
            fallbackBranch = fallbackBranch.get(),
        )
        File(outputDirectory.get().asFile, BUILD_INFO_FILE).writeText(renderBuildInfoFile(identity))
    }
}

/**
 * Registers [name], which writes [BUILD_INFO_FILE] from the overrides of [settings], else from the git checkout of the
 * app (the root project's folder, never SAGE's). Nothing here reads git or an override while the build configures, so a
 * new commit keeps the configuration cache. The caller chooses the output directory.
 */
internal fun Project.registerGenerateBuildInfoFile(
    name: String,
    settings: BuildInfoOverrideSettings,
    configure: GenerateBuildInfoFile.() -> Unit,
): TaskProvider<GenerateBuildInfoFile> = tasks.register(name, GenerateBuildInfoFile::class.java) {
    group = "build"
    repositoryRoot.set(isolated.rootProject.projectDirectory)
    branchOverride.set(buildInfoOverride(settings, "BRANCH", "branch"))
    commitOverride.set(buildInfoOverride(settings, "COMMIT", "commit"))
    timeMsOverride.set(buildInfoOverride(settings, "TIME_MS", "timeMs"))
    fallbackBranch.set(settings.fallbackBranch)
    configure()
}

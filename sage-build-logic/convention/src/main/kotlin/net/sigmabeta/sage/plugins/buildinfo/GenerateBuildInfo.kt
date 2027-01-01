package net.sigmabeta.sage.plugins.buildinfo

import net.sigmabeta.sage.plugins.versioning.AppPlatform
import net.sigmabeta.sage.plugins.versioning.AppVersion
import net.sigmabeta.sage.plugins.versioning.AppVersionResult
import net.sigmabeta.sage.plugins.versioning.appVersionResult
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
import org.gradle.api.tasks.TaskProvider
import org.gradle.api.tasks.UntrackedTask
import java.io.File

/**
 * The part of an app convention's extension (`sageAndroidApp`, `sageJsApp`, `sageDesktopApp`) that says where its
 * build info comes from when git can't or shouldn't supply it.
 */
interface BuildInfoOverrideSettings {
    /**
     * Prefix of the environment variables that override the build info: `<prefix>_BRANCH`, `<prefix>_COMMIT` and
     * `<prefix>_TIME_MS`, and where the build info holds them (not on Android) `<prefix>_VERSION` and
     * `<prefix>_VERSION_CODE`. Packages state the commit as given, so give the full hash. They are for builds without
     * `.git`, such as a container build whose context leaves it out.
     */
    val overrideEnvironmentPrefix: Property<String>

    /**
     * Prefix of the Gradle properties that override the build info: `<prefix>.branch`, `<prefix>.commit` and
     * `<prefix>.timeMs`, and where the build info holds them `<prefix>.version` and `<prefix>.versionCode`. The
     * environment variable wins when both are set.
     */
    val overridePropertyPrefix: Property<String>

    /** The branch when neither an override nor git supplies it. */
    val fallbackBranch: Property<String>
}

/**
 * The part of an app convention's extension (`sageJsApp`, `sageDesktopApp`) that configures its generated
 * build info object.
 */
interface BuildInfoSettings : BuildInfoOverrideSettings {
    /** The package of the generated object. */
    val buildInfoPackage: Property<String>

    /**
     * What the build info says when no override or git supplies it. The version name and code are what a dev build
     * states: by default the dev version, `0.0.0-dev` and 1.
     */
    val fallbackVersionName: Property<String>
    val fallbackVersionCode: Property<Int>
    val fallbackCommit: Property<String>
}

/** Sets the conventions of where the build info comes from; only the override prefixes differ by platform. */
fun BuildInfoOverrideSettings.overrideDefaults(environmentPrefix: String, propertyPrefix: String) {
    overrideEnvironmentPrefix.convention(environmentPrefix)
    overridePropertyPrefix.convention(propertyPrefix)
    fallbackBranch.convention("unknown")
}

/** Sets the conventions every generated build info object shares. */
fun BuildInfoSettings.defaults(environmentPrefix: String, propertyPrefix: String) {
    overrideDefaults(environmentPrefix, propertyPrefix)
    fallbackVersionName.convention(AppVersion.DEV.name)
    fallbackVersionCode.convention(AppVersion.DEV.code)
    fallbackCommit.convention("unknown")
}

/**
 * Writes `<objectName>.kt`, an app build's identity. It runs every time, so a commit made since the last build is
 * reflected; the Kotlin compile that consumes the file stays up to date when the content is byte-identical.
 */
@UntrackedTask(because = "Reads git, which is not a declared input, and is cheap.")
abstract class GenerateBuildInfo : DefaultTask() {
    /** The name of the generated object, e.g. `WebBuildInfo`. */
    @get:Internal
    protected abstract val objectName: String

    /** The platform the build info describes. */
    @get:Internal
    protected abstract val platform: AppPlatform

    /** The package of the generated object. */
    @get:Input
    abstract val packageName: Property<String>

    /** The task path named in the generated file's header. */
    @get:Input
    abstract val taskPath: Property<String>

    /** The directory git is run in. */
    @get:Internal
    abstract val repositoryRoot: DirectoryProperty

    @get:Input
    @get:Optional
    abstract val versionNameOverride: Property<String>

    @get:Input
    @get:Optional
    abstract val versionCodeOverride: Property<String>

    @get:Input
    @get:Optional
    abstract val branchOverride: Property<String>

    @get:Input
    @get:Optional
    abstract val commitOverride: Property<String>

    @get:Input
    @get:Optional
    abstract val timeMsOverride: Property<String>

    /**
     * The version of [platform] in the build's mode, or why a release has none. Unwrapped only when an override doesn't
     * supply both the name and the code, so overrides can version a release build without `.git`.
     */
    @get:Input
    abstract val appVersion: Property<AppVersionResult>

    @get:Input
    abstract val fallbackVersionName: Property<String>

    @get:Input
    abstract val fallbackVersionCode: Property<Int>

    @get:Input
    abstract val fallbackBranch: Property<String>

    @get:Input
    abstract val fallbackCommit: Property<String>

    @get:OutputDirectory
    abstract val outputDirectory: DirectoryProperty

    @TaskAction
    fun generate() {
        val overrides = BuildInfoOverrides(
            versionName = versionNameOverride.orNull,
            versionCode = versionCodeOverride.orNull,
            branch = branchOverride.orNull,
            commit = commitOverride.orNull,
            timeMs = timeMsOverride.orNull,
        )
        val info = resolveBuildInfo(
            overrides = overrides,
            appVersion = if (overrides.versionOverridden()) null else appVersion.get().get(),
            git = ProcessGitReader(repositoryRoot.get().asFile),
            fallbacks = BuildInfoFallbacks(
                versionName = fallbackVersionName.get(),
                versionCode = fallbackVersionCode.get(),
                branch = fallbackBranch.get(),
                commit = fallbackCommit.get(),
            ),
        )
        write(info)
    }

    /** Writes the generated outputs for [info]; by default `<objectName>.kt` holding [info] (see [renderBuildInfo]). */
    protected open fun write(info: BuildInfo) {
        writeSource(renderBuildInfo(packageName.get(), objectName, taskPath.get(), info))
    }

    /** Writes [source] as `<objectName>.kt` under [outputDirectory]. */
    protected fun writeSource(source: String) {
        val target = File(outputDirectory.get().asFile, buildInfoPath(packageName.get(), objectName))
        target.parentFile.mkdirs()
        target.writeText(source)
    }
}

/**
 * One override of the build info: the first non-blank of the environment variable `<prefix>_[environment]` and the
 * Gradle property `<prefix>.[property]`, with the prefixes of [settings]. Read by the task that takes it as an input.
 */
internal fun Project.buildInfoOverride(
    settings: BuildInfoOverrideSettings,
    environment: String,
    property: String,
): Provider<String> = firstNonBlank(
    providers.environmentVariable(settings.overrideEnvironmentPrefix.map { "${it}_$environment" }),
    providers.gradleProperty(settings.overridePropertyPrefix.map { "$it.$property" }),
)

/**
 * Registers [name], a [T] that generates into `build/generated/<outputName>` from [settings]: each override is the
 * first non-blank of its environment variable and its Gradle property, and the version is [platform]'s in the build's
 * mode. Nothing here reads git or an override while the build configures.
 */
fun <T : GenerateBuildInfo> Project.registerGenerateBuildInfo(
    name: String,
    type: Class<T>,
    settings: BuildInfoSettings,
    platform: AppPlatform,
    outputName: String,
    configure: T.() -> Unit = {},
): TaskProvider<T> {
    val projectPath = path
    // The same version as every other platform, in the build's mode, with this platform's digit.
    val version = appVersionResult(platform)
    return tasks.register(name, type) {
        group = "build"
        packageName.set(settings.buildInfoPackage)
        taskPath.set(if (projectPath == ":") ":$name" else "$projectPath:$name")
        repositoryRoot.set(isolated.rootProject.projectDirectory)
        outputDirectory.set(layout.buildDirectory.dir("generated/$outputName"))

        fun override(environment: String, property: String) = buildInfoOverride(settings, environment, property)
        versionNameOverride.set(override("VERSION", "version"))
        versionCodeOverride.set(override("VERSION_CODE", "versionCode"))
        branchOverride.set(override("BRANCH", "branch"))
        commitOverride.set(override("COMMIT", "commit"))
        timeMsOverride.set(override("TIME_MS", "timeMs"))
        appVersion.set(version)

        fallbackVersionName.set(settings.fallbackVersionName)
        fallbackVersionCode.set(settings.fallbackVersionCode)
        fallbackBranch.set(settings.fallbackBranch)
        fallbackCommit.set(settings.fallbackCommit)
        configure()
    }
}

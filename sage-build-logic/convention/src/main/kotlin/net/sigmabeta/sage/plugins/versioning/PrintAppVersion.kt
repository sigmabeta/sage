package net.sigmabeta.sage.plugins.versioning

import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.Optional
import org.gradle.api.tasks.TaskAction
import org.gradle.api.tasks.UntrackedTask
import org.gradle.api.tasks.options.Option

/** The `--platform` value naming [AppPlatform]: its name in lower case. */
fun AppPlatform.optionValue(): String = name.lowercase()

/** The platform `--platform` names, ignoring case; an unknown or missing name fails and lists the valid ones. */
fun appPlatformOption(value: String?): AppPlatform =
    AppPlatform.entries.firstOrNull { it.optionValue().equals(value?.trim(), ignoreCase = true) }
        ?: throw GradleException(
            "printAppVersion needs --platform=<${AppPlatform.entries.joinToString("|") { it.optionValue() }}>" +
                (value?.let { ", not '$it'" } ?: ""),
        )

/** What `printAppVersion` prints: one stable `key=value` line each for the name, code and package version. */
fun renderAppVersion(version: AppVersion): String =
    "name=${version.name}\ncode=${version.code}\npackageVersion=${version.packageVersion}"

/**
 * Prints one platform's standard tag-derived version as `key=value` lines, for CI steps that need it outside
 * Gradle (a container build without `.git`, say). It reads git only for the platform asked for, when it runs.
 * A fallback or a code of 0 is printed all the same, with a warning, as desktop and web builds do.
 */
@UntrackedTask(because = "Prints the version from git; it has no outputs.")
abstract class PrintAppVersion : DefaultTask() {
    @get:Input
    @get:Optional
    @get:Option(option = "platform", description = "The platform whose version to print: android, desktop or web.")
    abstract val platform: Property<String>

    @get:Internal
    abstract val android: Property<AppVersion>

    @get:Internal
    abstract val desktop: Property<AppVersion>

    @get:Internal
    abstract val web: Property<AppVersion>

    @TaskAction
    fun print() {
        val platform = appPlatformOption(platform.orNull)
        val version = when (platform) {
            AppPlatform.Android -> android
            AppPlatform.Desktop -> desktop
            AppPlatform.Web -> web
        }.get()
        appVersionWarning(version, platform)?.let { logger.warn(it) }
        logger.quiet(renderAppVersion(version))
    }
}

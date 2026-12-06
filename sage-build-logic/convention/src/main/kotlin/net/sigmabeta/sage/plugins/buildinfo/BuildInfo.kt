package net.sigmabeta.sage.plugins.buildinfo

import net.sigmabeta.sage.plugins.versioning.AppPlatform
import net.sigmabeta.sage.plugins.versioning.AppVersion
import org.gradle.api.provider.Provider
import java.io.File

/** Runs git and returns its trimmed output, or null when git fails, prints nothing or is missing. */
fun interface GitReader {
    fun read(vararg args: String): String?
}

/** Reads from the real `git` executable, run in [directory]. */
class ProcessGitReader(
    private val directory: File,
    private val executable: String = "git",
) : GitReader {
    override fun read(vararg args: String): String? = try {
        val process = ProcessBuilder(listOf(executable) + args)
            .directory(directory)
            .redirectErrorStream(true)
            .start()
        val output = process.inputStream.bufferedReader().use { it.readText() }.trim()
        if (process.waitFor() == 0) output.ifBlank { null } else null
    } catch (_: Exception) {
        null
    }
}

/** Values supplied by the build itself, for checkouts that have no `.git`. Blank is the same as absent. */
data class BuildInfoOverrides(
    val versionName: String? = null,
    val versionCode: String? = null,
    val branch: String? = null,
    val commit: String? = null,
    val timeMs: String? = null,
)

/** What a value becomes when neither an override nor git can supply it. */
data class BuildInfoFallbacks(
    val versionName: String = AppVersion.FALLBACK.name,
    val versionCode: Int = 0,
    val branch: String = "unknown",
    val commit: String = "unknown",
)

/** An app build's identity, as the generated `<Platform>BuildInfo` object states it. */
data class BuildInfo(
    val versionName: String,
    val versionCode: Int,
    val buildTimeMs: Long?,
    val branch: String,
    val commit: String,
)

/**
 * Each value comes from its override, else from git, else from [fallbacks]. The version name and code come from
 * git through [tagVersion], the standard tag-derived version every platform shares; one that is not
 * [AppVersion.fromTag] counts as absent.
 */
fun resolveBuildInfo(
    overrides: BuildInfoOverrides,
    tagVersion: AppVersion?,
    git: GitReader,
    fallbacks: BuildInfoFallbacks,
): BuildInfo {
    val tagged = tagVersion?.takeIf { it.fromTag }
    return BuildInfo(
        versionName = overrides.versionName.usable() ?: tagged?.name ?: fallbacks.versionName,
        versionCode = overrides.versionCode.usable()?.toIntOrNull() ?: tagged?.code ?: fallbacks.versionCode,
        branch = overrides.branch.usable()
            ?: git.read("rev-parse", "--abbrev-ref", "HEAD")
            ?: fallbacks.branch,
        commit = overrides.commit.usable()
            ?: git.read("rev-parse", "--short", "HEAD")
            ?: fallbacks.commit,
        buildTimeMs = overrides.timeMs.usable()?.toLongOrNull()
            ?: git.read("log", "-1", "--format=%ct")?.toLongOrNull()?.times(1000L),
    )
}

private fun String?.usable(): String? = this?.takeIf { it.isNotBlank() }

/**
 * What the [platform] build should warn about, or null: no tag and no version override, or a tag-derived code of 0
 * that no code override replaces. A value an override supplies is never warned about.
 */
fun buildInfoWarning(platform: AppPlatform, overrides: BuildInfoOverrides, tagVersion: AppVersion, info: BuildInfo): String? {
    val build = "the ${platform.name.lowercase()} build"
    return when {
        !tagVersion.fromTag && overrides.versionName.usable() == null ->
            "No git tag is reachable from HEAD (no tags, a shallow clone, or no .git), and no version override is " +
                "set: $build is versioned ${info.versionName}."
        tagVersion.codeProblem != null && overrides.versionCode.usable()?.toIntOrNull() == null ->
            "${build.replaceFirstChar(Char::uppercase)} is versioned ${info.versionName}. ${tagVersion.codeProblem}"
        else -> null
    }
}

/** [primary] unless it is absent or blank, else [secondary] unless it is absent or blank. */
fun firstNonBlank(primary: Provider<String>, secondary: Provider<String>): Provider<String> =
    primary.map { it.takeIf(String::isNotBlank) }.orElse(secondary.map { it.takeIf(String::isNotBlank) })

/** Where the generated `<objectName>.kt` goes under its source root. */
fun buildInfoPath(packageName: String, objectName: String): String = packageName.replace('.', '/') + "/$objectName.kt"

/**
 * How the generated object declares its values.
 *
 * - [Const] inlines them into every reader: a reader can use them in a constant expression, but Kotlin's
 *   incremental compiler recompiles every file that reads a value whenever it changes.
 * - [Val] compiles them to getters: the object's ABI never changes, so only the generated file recompiles when a
 *   new commit changes its text.
 */
enum class BuildInfoValues { Const, Val }

private fun kotlinString(value: String): String = value
    .replace("\\", "\\\\")
    .replace("\"", "\\\"")
    .replace("$", "\\$")
    .replace("\n", "\\n")
    .replace("\r", "\\r")

/** The Kotlin source of the `internal object [objectName]`, byte for byte the same for the same inputs. */
fun renderBuildInfo(
    packageName: String,
    objectName: String,
    generatedBy: String,
    info: BuildInfo,
    values: BuildInfoValues,
): String = buildString {
    // A nullable value can't be const either way.
    val constant = if (values == BuildInfoValues.Const) "const val" else "val"
    appendLine("package $packageName")
    appendLine()
    appendLine("/** Generated by $generatedBy — do not edit. */")
    appendLine("internal object $objectName {")
    appendLine("    $constant VERSION_NAME: String = \"${kotlinString(info.versionName)}\"")
    appendLine("    $constant VERSION_CODE: Int = ${info.versionCode}")
    appendLine("    val BUILD_TIME_MS: Long? = ${info.buildTimeMs?.let { "${it}L" } ?: "null"}")
    appendLine("    $constant BUILD_BRANCH: String = \"${kotlinString(info.branch)}\"")
    appendLine("    $constant BUILD_COMMIT: String = \"${kotlinString(info.commit)}\"")
    appendLine("}")
}

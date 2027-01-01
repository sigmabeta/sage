package net.sigmabeta.sage.plugins.buildinfo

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

/** What a value becomes when no override supplies it and git can't, or, for the version, in a dev build. */
data class BuildInfoFallbacks(
    val versionName: String = AppVersion.DEV.name,
    val versionCode: Int = AppVersion.DEV.code,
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
 * [appVersion], the build's version in its [net.sigmabeta.sage.plugins.versioning.VersioningMode] (a release's tag or
 * a nightly's date), which every platform shares; null (not needed, as both are overridden) or [AppVersion.DEV] counts
 * as absent, so a dev build states the fallbacks. On a detached HEAD, which has no branch, the branch is the short
 * commit.
 */
fun resolveBuildInfo(
    overrides: BuildInfoOverrides,
    appVersion: AppVersion?,
    git: GitReader,
    fallbacks: BuildInfoFallbacks,
): BuildInfo {
    val versioned = appVersion?.takeIf { it != AppVersion.DEV }
    return BuildInfo(
        versionName = overrides.versionName.usable() ?: versioned?.name ?: fallbacks.versionName,
        versionCode = overrides.versionCode.usable()?.toIntOrNull() ?: versioned?.code ?: fallbacks.versionCode,
        branch = resolveBranch(overrides.branch, git, fallbacks.branch),
        commit = overrides.commit.usable() ?: readShortCommit(git) ?: fallbacks.commit,
        buildTimeMs = resolveCommitTimeMs(overrides.timeMs, git),
    )
}

/**
 * Which commit an app was built from: what a package carries in [BUILD_INFO_FILE], as its version is in the package's
 * own metadata. [commit] is the full hash, for other programs to compare.
 */
data class BuildIdentity(val branch: String, val commit: String, val commitTimeMs: Long?)

/**
 * The branch, full commit and commit time, each from its override, else from git, else [fallbackBranch],
 * [UNKNOWN_COMMIT] and no time. On a detached HEAD, which has no branch, the branch is the short commit.
 */
fun resolveBuildIdentity(
    branchOverride: String?,
    commitOverride: String?,
    timeMsOverride: String?,
    git: GitReader,
    fallbackBranch: String,
): BuildIdentity = BuildIdentity(
    branch = resolveBranch(branchOverride, git, fallbackBranch),
    commit = commitOverride.usable() ?: readFullCommit(git) ?: UNKNOWN_COMMIT,
    commitTimeMs = resolveCommitTimeMs(timeMsOverride, git),
)

/** The packaged commit when neither an override nor git supplies it. */
private const val UNKNOWN_COMMIT = "unknown"

/** What `git rev-parse --abbrev-ref HEAD` prints when HEAD is detached. */
private const val DETACHED_HEAD = "HEAD"

/** The branch every platform reports: [override], else git's, or the short commit on a detached HEAD, else [fallback]. */
private fun resolveBranch(override: String?, git: GitReader, fallback: String): String =
    override.usable()
        ?: git.read("rev-parse", "--abbrev-ref", "HEAD")?.let { if (it == DETACHED_HEAD) readShortCommit(git) else it }
        ?: fallback

private fun readShortCommit(git: GitReader): String? = git.read("rev-parse", "--short", "HEAD")

private val fullHash = Regex("[0-9a-f]{40}|[0-9a-f]{64}")

/** The full hash of HEAD, without the warnings git may print beside it. */
private fun readFullCommit(git: GitReader): String? =
    git.read("rev-parse", "--verify", "HEAD")?.lines()?.firstOrNull(fullHash::matches)

private fun resolveCommitTimeMs(override: String?, git: GitReader): Long? =
    override.usable()?.toLongOrNull() ?: git.read("log", "-1", "--format=%ct")?.toLongOrNull()?.times(1000L)

private fun String?.usable(): String? = this?.takeIf { it.isNotBlank() }

/** Whether [overrides] supply both the version name and code, so the build needn't know its own version. */
fun BuildInfoOverrides.versionOverridden(): Boolean =
    versionName.usable() != null && versionCode.usable()?.toIntOrNull() != null

/** [primary] unless it is absent or blank, else [secondary] unless it is absent or blank. */
fun firstNonBlank(primary: Provider<String>, secondary: Provider<String>): Provider<String> =
    primary.map { it.takeIf(String::isNotBlank) }.orElse(secondary.map { it.takeIf(String::isNotBlank) })

/** Where the generated `<objectName>.kt` goes under its source root. */
fun buildInfoPath(packageName: String, objectName: String): String = packageName.replace('.', '/') + "/$objectName.kt"

/** [value] escaped for a double-quoted Kotlin literal. */
internal fun kotlinString(value: String): String = value
    .replace("\\", "\\\\")
    .replace("\"", "\\\"")
    .replace("$", "\\$")
    .replace("\n", "\\n")
    .replace("\r", "\\r")

/**
 * The Kotlin source of the `internal object [objectName]` holding [info] as plain `val`s, byte for byte the same for
 * the same inputs. They are not `const`: a `const` is inlined into every file that reads it, so Kotlin's incremental
 * compiler would recompile all of those files on every new commit; a `val` compiles to a getter whose signature never
 * changes, so only this file recompiles.
 */
fun renderBuildInfo(packageName: String, objectName: String, generatedBy: String, info: BuildInfo): String = buildString {
    appendLine("package $packageName")
    appendLine()
    appendLine("/** Generated by $generatedBy — do not edit. */")
    appendLine("internal object $objectName {")
    appendLine("    val VERSION_NAME: String = \"${kotlinString(info.versionName)}\"")
    appendLine("    val VERSION_CODE: Int = ${info.versionCode}")
    appendLine("    val BUILD_TIME_MS: Long? = ${info.buildTimeMs?.let { "${it}L" } ?: "null"}")
    appendLine("    val BUILD_BRANCH: String = \"${kotlinString(info.branch)}\"")
    appendLine("    val BUILD_COMMIT: String = \"${kotlinString(info.commit)}\"")
    appendLine("}")
}

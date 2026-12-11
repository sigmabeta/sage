package net.sigmabeta.sage.plugins.versioning

import org.gradle.api.GradleException
import org.gradle.api.Project
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.provider.Property
import org.gradle.api.provider.Provider
import org.gradle.api.provider.ValueSource
import org.gradle.api.provider.ValueSourceParameters
import java.io.File
import java.io.Serializable

/**
 * An app build's version on one platform, in the build's [VersioningMode].
 *
 * @property name the release tag (`3.1.0`), the nightly date (`261210`), or [SYNTHETIC_VERSION_NAME] in a dev build.
 * @property code the standard layout's code for a release, `YYMMDD * 10 + platform digit` for a nightly, or
 *   [SYNTHETIC_VERSION_CODE] in a dev build.
 * @property packageVersion numeric `MAJOR.MINOR.PATCH` for jpackage and the Compose desktop `packageVersion`: the
 *   tag's numbers (macOS refuses a major of 0, so a major below 1 packages as 1), `YY.MM.DD` without leading zeros
 *   for a nightly, or `1.0.0` in a dev build.
 */
data class AppVersion(
    val name: String,
    val code: Int,
    val packageVersion: String,
) : Serializable {
    companion object {
        /** A dev build's version on every platform: the same constant Android's variants get. */
        val DEV = AppVersion(name = SYNTHETIC_VERSION_NAME, code = SYNTHETIC_VERSION_CODE, packageVersion = "1.0.0")

        private const val serialVersionUID = 2L
    }
}

/**
 * The tags a release reads, as a `git describe --match` glob: they start like `X.Y.Z`. It keeps out the rolling
 * `nightly` tag, and `v`-prefixed or other tags; [checkReleaseTag] then refuses anything that isn't exactly `X.Y.Z`.
 */
const val RELEASE_TAG_GLOB = "[0-9]*.[0-9]*.[0-9]*"

private val STRICT_RELEASE_TAG = Regex("""(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)""")

/**
 * [rawTagName] when a release may be built from it: it is exactly `X.Y.Z` (digits only, no leading zero) and HEAD is
 * on it ([commitsSinceTag] is 0). Fails with an [IllegalArgumentException] that says what to do otherwise.
 */
fun checkReleaseTag(rawTagName: String, commitsSinceTag: Int): String {
    require(STRICT_RELEASE_TAG.matches(rawTagName)) {
        "SAGE: a release is built from a tag of the form X.Y.Z (digits only, no leading zero, e.g. 3.1.0), but the " +
            "latest tag is '$rawTagName'. Tag the release commit X.Y.Z, without a prefix or a pre-release label."
    }
    require(commitsSinceTag == 0) {
        "SAGE: a release is built on the commit its tag names, but HEAD is $commitsSinceTag commit(s) after tag " +
            "'$rawTagName'. Tag the commit being released, or check out the tagged commit."
    }
    return rawTagName
}

/**
 * [pack] for the strict release tag [rawTagName]: rethrows a component that doesn't fit the standard layout (a minor
 * or patch of 10 or more, a major past the Play maximum) with the tag named.
 */
internal inline fun <T> packReleaseTag(rawTagName: String, pack: () -> T): T = try {
    pack()
} catch (e: IllegalArgumentException) {
    throw IllegalArgumentException("SAGE: release tag '$rawTagName' doesn't fit the standard version code: ${e.message}", e)
} catch (e: IllegalStateException) {
    throw IllegalArgumentException("SAGE: release tag '$rawTagName' doesn't fit the standard version code: ${e.message}", e)
}

/** The standard layout's code for the release tag [rawTagName] of [platform], checked by [checkReleaseTag]. */
fun releaseVersionCode(platform: AppPlatform, rawTagName: String, commitsSinceTag: Int, env: (String) -> String?): Int {
    checkReleaseTag(rawTagName, commitsSinceTag)
    return packReleaseTag(rawTagName) {
        calculateVersionCode(AppVersioning.standardLayout(platform), VersionInputs(rawTagName, commitsSinceTag, env = env)).value
    }
}

private val DESCRIBE = Regex("""(.*)-(\d+)-g([0-9a-f]{7,40})""")

/**
 * The release version of [platform] from `git describe --tags --long --match` [RELEASE_TAG_GLOB] output
 * (`<tag>-<commits>-g<hash>`, read the way the app-versioning plugin reads it): the tag as the name, the standard
 * layout's code and the tag's numbers as the package version. Fails when there is no tag, when it isn't strict
 * `X.Y.Z`, when HEAD is past it, or when the layout can't pack it, as an Android release does.
 */
fun releaseAppVersion(describe: String?, platform: AppPlatform, env: (String) -> String?): AppVersion {
    val match = describe?.trim()?.let(DESCRIBE::matchEntire)
        ?: throw GradleException(
            "SAGE: the ${platform.optionValue()} release has no version: no X.Y.Z tag is reachable from HEAD (no tags, " +
                "a shallow clone, or no .git). Build a release from a clone with its tags (in CI, check out with full " +
                "history and tags, e.g. actions/checkout with fetch-depth: 0), on the tagged commit.",
        )
    val tag = match.groupValues[1]
    val commits = match.groupValues[2].toInt()
    val code = try {
        releaseVersionCode(platform, tag, commits, env)
    } catch (e: IllegalArgumentException) {
        throw GradleException(e.message.orEmpty(), e)
    }
    val (major, minor, patch) = tag.split('.').map(String::toInt)
    return AppVersion(name = tag, code = code, packageVersion = "${major.coerceAtLeast(1)}.$minor.$patch")
}

/** The nightly version of [platform] for [date]: the date as the name, `YYMMDD * 10 + digit`, `YY.MM.DD`. */
fun nightlyAppVersion(date: NightlyDate, platform: AppPlatform): AppVersion =
    AppVersion(name = date.value, code = date.code(platform), packageVersion = date.packageVersion)

/**
 * `git describe --tags --long --match` [RELEASE_TAG_GLOB] in [directory]: the command the app-versioning plugin runs
 * with SAGE's `tagFilter`. Null when git fails or prints nothing.
 */
internal fun gitDescribe(directory: File): String? = try {
    val process = ProcessBuilder("git", "describe", "--tags", "--long", "--match", RELEASE_TAG_GLOB)
        .directory(directory)
        .redirectError(ProcessBuilder.Redirect.DISCARD)
        .start()
    val output = process.inputStream.bufferedReader().use { it.readText() }.trim()
    if (process.waitFor() == 0) output.ifBlank { null } else null
} catch (_: java.io.IOException) {
    null
}

/**
 * An [AppVersion], or why a release has none. A consumer that may not need the version (build info whose overrides
 * supply it) holds this and calls [get] only when it does, so it fails only then.
 */
data class AppVersionResult(val version: AppVersion?, val failure: String?) : Serializable {
    /** The version, or a failure saying why there is none. */
    fun get(): AppVersion = version ?: throw GradleException(failure.orEmpty())

    private companion object {
        private const val serialVersionUID = 1L
    }
}

/**
 * A release's [AppVersionResult]: runs [gitDescribe] in the repository and reads it with [releaseAppVersion]. A value
 * source, so the configuration cache reruns it on reuse and a new commit or tag is never served stale.
 */
abstract class ReleaseAppVersionSource : ValueSource<AppVersionResult, ReleaseAppVersionSource.Parameters> {
    interface Parameters : ValueSourceParameters {
        val repositoryRoot: DirectoryProperty
        val platform: Property<AppPlatform>
    }

    override fun obtain(): AppVersionResult = try {
        val describe = gitDescribe(parameters.repositoryRoot.get().asFile)
        AppVersionResult(releaseAppVersion(describe, parameters.platform.get(), System::getenv), failure = null)
    } catch (e: GradleException) {
        AppVersionResult(version = null, failure = e.message)
    }
}

/**
 * The [AppVersionResult] of [platform] in this build's [VersioningMode]. Only a release reads git, through
 * [ReleaseAppVersionSource], and only when the value is read; a nightly or dev build's version is a constant.
 */
fun Project.appVersionResult(platform: AppPlatform): Provider<AppVersionResult> = when (val mode = versioningMode()) {
    VersioningMode.Dev -> providers.provider { AppVersionResult(AppVersion.DEV, failure = null) }
    is VersioningMode.Nightly -> AppVersionResult(nightlyAppVersion(mode.date, platform), failure = null)
        .let { result -> providers.provider { result } }
    VersioningMode.Release -> providers.of(ReleaseAppVersionSource::class.java) {
        parameters.repositoryRoot.set(isolated.rootProject.projectDirectory)
        parameters.platform.set(platform)
    }
}

/**
 * The [AppVersion] of [platform] in this build's [VersioningMode] ([appVersionResult]). A release that can't be
 * versioned fails when the value is read.
 */
fun Project.appVersion(platform: AppPlatform): Provider<AppVersion> = appVersionResult(platform).map { it.get() }

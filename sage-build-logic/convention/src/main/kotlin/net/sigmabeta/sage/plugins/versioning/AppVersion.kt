package net.sigmabeta.sage.plugins.versioning

import org.gradle.api.Project
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.logging.Logging
import org.gradle.api.provider.Property
import org.gradle.api.provider.Provider
import org.gradle.api.provider.ValueSource
import org.gradle.api.provider.ValueSourceParameters
import java.io.File
import java.io.Serializable

/**
 * An app build's version from the latest git tag, the same on every platform.
 *
 * @property name `<tag>.<commits since the tag>`, as on Android.
 * @property code the standard layout's code with the platform's digit.
 * @property packageVersion numeric `MAJOR.MINOR.PATCH` for jpackage and the Compose desktop
 *   `packageVersion`: the tag's numbers with any pre-release label dropped. macOS refuses a major of 0, so a
 *   major below 1 packages as 1.
 * @property fromTag false when no tag was reachable and this is the 0.0.0 fallback.
 * @property codeProblem why [code] is 0 although a tag was found (the tag can't be read as a version, or the
 *   standard layout can't pack it); null when the code is the layout's. Desktop and web never fail on it: the
 *   consumer logs it once and the build goes on.
 */
data class AppVersion(
    val name: String,
    val code: Int,
    val packageVersion: String,
    val fromTag: Boolean,
    val codeProblem: String? = null,
) : Serializable {
    companion object {
        /** What a build without a reachable tag (no tags, a shallow clone, no `.git`) is versioned as. */
        val FALLBACK = AppVersion(name = "0.0.0", code = 0, packageVersion = "1.0.0", fromTag = false)

        private const val serialVersionUID = 1L
    }
}

private val DESCRIBE = Regex("""(.*)-(\d+)-g([0-9a-f]{7,40})""")

/** `<major>[.<minor>[.<patch>]]`, all digits, before any `-<label>`. */
private val VERSION_NUMBERS = Regex("""\d+(\.\d+){0,2}""")

/**
 * The version of [platform] from `git describe --tags --long` output (`<tag>-<commits>-g<hash>`, read the way the
 * app-versioning plugin reads it), or [AppVersion.FALLBACK] when there is none.
 *
 * Unlike an Android release, this never fails: desktop and web resolve their version on every build, dev builds
 * included. The name is always `<tag>.<commits>`. A tag whose numbers don't read as
 * `<major>[.<minor>[.<patch>]]` takes the fallback code and package version; a tag the standard layout can't
 * pack (an unknown pre-release label, a hundredth commit past the tag, a minor of 10) keeps its package version
 * and takes code 0. Either way [AppVersion.codeProblem] says why.
 */
fun appVersionFromDescribe(describe: String?, platform: AppPlatform, env: (String) -> String?): AppVersion {
    val match = describe?.trim()?.let(DESCRIBE::matchEntire) ?: return AppVersion.FALLBACK
    val tag = match.groupValues[1]
    val commits = match.groupValues[2].toInt()
    val name = calculateVersionName(tag, commits)

    if (!VERSION_NUMBERS.matches(tag.substringBefore('-'))) {
        return AppVersion(
            name = name,
            code = AppVersion.FALLBACK.code,
            packageVersion = AppVersion.FALLBACK.packageVersion,
            fromTag = true,
            codeProblem = "Tag '$tag' does not read as <major>[.<minor>[.<patch>]][-<label>]: using version code " +
                "${AppVersion.FALLBACK.code} and package version ${AppVersion.FALLBACK.packageVersion}.",
        )
    }

    val layout = AppVersioning.standardLayout(platform)
    val parsed = parseTag(layout, tag)
    val packageVersion = "${parsed.major.coerceAtLeast(1)}.${parsed.minor}.${parsed.patch}"
    return try {
        AppVersion(name, calculateVersionCode(layout, VersionInputs(tag, commits, env = env)).value, packageVersion, fromTag = true)
    } catch (e: IllegalArgumentException) {
        unpackable(name, packageVersion, tag, commits, e)
    } catch (e: IllegalStateException) {
        unpackable(name, packageVersion, tag, commits, e)
    }
}

private fun unpackable(name: String, packageVersion: String, tag: String, commits: Int, cause: RuntimeException) = AppVersion(
    name = name,
    code = 0,
    packageVersion = packageVersion,
    fromTag = true,
    codeProblem = "$commits commits past tag '$tag': the version code is outside the standard layout " +
        "(${cause.message}); using 0.",
)

/** What a build reading [version] for [platform] should warn about, or null when nothing. */
fun appVersionWarning(version: AppVersion, platform: AppPlatform): String? = when {
    !version.fromTag ->
        "No git tag is reachable from HEAD (no tags, a shallow clone, or no .git): the ${platform.name.lowercase()} " +
            "build is versioned ${version.name}."
    version.codeProblem != null -> "The ${platform.name.lowercase()} build is versioned ${version.name}. ${version.codeProblem}"
    else -> null
}

/**
 * `git describe --tags --long` in [directory]: the command the app-versioning plugin runs to find the latest tag and
 * the commits since it. Null when git fails or prints nothing.
 */
internal fun gitDescribe(directory: File): String? = try {
    val process = ProcessBuilder("git", "describe", "--tags", "--long")
        .directory(directory)
        .redirectError(ProcessBuilder.Redirect.DISCARD)
        .start()
    val output = process.inputStream.bufferedReader().use { it.readText() }.trim()
    if (process.waitFor() == 0) output.ifBlank { null } else null
} catch (_: java.io.IOException) {
    null
}

/**
 * Runs `git describe --tags --long` in the repository and turns it into an [AppVersion]. A value source, so the
 * configuration cache reruns it on reuse and a new commit or tag is never served stale.
 */
abstract class AppVersionSource : ValueSource<AppVersion, AppVersionSource.Parameters> {
    interface Parameters : ValueSourceParameters {
        val repositoryRoot: DirectoryProperty
        val platform: Property<AppPlatform>
    }

    override fun obtain(): AppVersion =
        appVersionFromDescribe(gitDescribe(parameters.repositoryRoot.get().asFile), parameters.platform.get(), System::getenv)
}

/**
 * The [AppVersion] of [platform] for the repository this build's root project is in, without a word when it falls
 * back: for a consumer that has overrides of its own and says so itself.
 */
fun Project.appVersionSource(platform: AppPlatform): Provider<AppVersion> =
    providers.of(AppVersionSource::class.java) {
        parameters.repositoryRoot.set(isolated.rootProject.projectDirectory)
        parameters.platform.set(platform)
    }

/** The [AppVersion] of [platform]; reading the 0.0.0 fallback, or a code of 0 for a tag that can't be packed, logs a warning. */
fun Project.appVersion(platform: AppPlatform): Provider<AppVersion> =
    appVersionSource(platform).map { version ->
        version.also { appVersionWarning(it, platform)?.let { warning -> Logging.getLogger(AppVersionSource::class.java).warn(warning) } }
    }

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
 */
data class AppVersion(val name: String, val code: Int, val packageVersion: String, val fromTag: Boolean) : Serializable {
    companion object {
        /** What a build without a reachable tag (no tags, a shallow clone, no `.git`) is versioned as. */
        val FALLBACK = AppVersion(name = "0.0.0", code = 0, packageVersion = "1.0.0", fromTag = false)

        private const val serialVersionUID = 1L
    }
}

private val DESCRIBE = Regex("""(.*)-(\d+)-g([0-9a-f]{7,40})""")

/**
 * The version of [platform] from `git describe --tags --long` output (`<tag>-<commits>-g<hash>`, read the way the
 * app-versioning plugin reads it), or [AppVersion.FALLBACK] when there is none. A tag the standard layout can't
 * pack (an unknown pre-release label, a hundredth commit past the tag) fails, as it does on Android.
 */
fun appVersionFromDescribe(describe: String?, platform: AppPlatform, env: (String) -> String?): AppVersion {
    val match = describe?.trim()?.let(DESCRIBE::matchEntire) ?: return AppVersion.FALLBACK
    val tag = match.groupValues[1]
    val commits = match.groupValues[2].toInt()
    val layout = AppVersioning.standardLayout(platform)
    val parsed = parseTag(layout, tag)
    return AppVersion(
        name = calculateVersionName(tag, commits),
        code = calculateVersionCode(layout, VersionInputs(tag, commits, env = env)).value,
        packageVersion = "${parsed.major.coerceAtLeast(1)}.${parsed.minor}.${parsed.patch}",
        fromTag = true,
    )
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
        appVersionFromDescribe(describe(parameters.repositoryRoot.get().asFile), parameters.platform.get(), System::getenv)

    private fun describe(directory: File): String? = try {
        val process = ProcessBuilder("git", "describe", "--tags", "--long")
            .directory(directory)
            .redirectError(ProcessBuilder.Redirect.DISCARD)
            .start()
        val output = process.inputStream.bufferedReader().use { it.readText() }
        if (process.waitFor() == 0) output else null
    } catch (_: java.io.IOException) {
        null
    }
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

/** The [AppVersion] of [platform]; reading the 0.0.0 fallback logs a warning that says so. */
fun Project.appVersion(platform: AppPlatform): Provider<AppVersion> =
    appVersionSource(platform).map { version -> version.also { warnIfFallback(it, platform) } }

private fun warnIfFallback(version: AppVersion, platform: AppPlatform) {
    if (version.fromTag) return
    Logging.getLogger(AppVersionSource::class.java).warn(
        "No git tag is reachable from HEAD (no tags, a shallow clone, or no .git): the ${platform.name.lowercase()} " +
            "build is versioned ${version.name}.",
    )
}

package net.sigmabeta.sage.plugins.versioning

import io.github.reactivecircus.appversioning.AppVersioningExtension
import io.github.reactivecircus.appversioning.GitTag
import io.github.reactivecircus.appversioning.VariantInfo
import io.github.reactivecircus.appversioning.tasks.GenerateAppVersionInfo
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.provider.Property
import org.gradle.api.provider.Provider
import org.gradle.api.provider.ProviderFactory
import org.gradle.api.provider.ValueSource
import org.gradle.api.provider.ValueSourceParameters
import java.io.File
import java.io.IOException

/**
 * Whether the app-versioning plugin can't version this checkout: it looks for `.git/refs` and `.git/HEAD` under the
 * root project and fails ("is not a git root directory") when `.git` is not a directory, as in a linked worktree,
 * where `.git` is a file pointing at the main repository.
 */
internal fun isLinkedCheckout(rootDirectory: File): Boolean = !File(rootDirectory, ".git").isDirectory

/**
 * `git describe [--match <tagFilter>] --tags --long` in [directory]: the command the app-versioning plugin runs to
 * find the latest tag and the commits since it. Null when git fails or prints nothing.
 */
internal fun gitDescribe(directory: File, tagFilter: String? = null): String? = try {
    val command = buildList {
        add("git")
        add("describe")
        if (!tagFilter.isNullOrBlank()) {
            add("--match")
            add(tagFilter)
        }
        add("--tags")
        add("--long")
    }
    val process = ProcessBuilder(command)
        .directory(directory)
        .redirectError(ProcessBuilder.Redirect.DISCARD)
        .start()
    val output = process.inputStream.bufferedReader().use { it.readText() }.trim()
    if (process.waitFor() == 0) output.ifBlank { null } else null
} catch (_: IOException) {
    null
}

/** The plugin's own reading of describe output (`GitTag.toGitTag`): `<tag>-<commits>-g<hash>`, or null. */
private val PLUGIN_DESCRIBE = Regex("""(.*)-(\d+)-g([0-9,a-f]{7,40})$""")

fun gitTagFromDescribe(describe: String?): GitTag? {
    val match = describe?.trim()?.let(PLUGIN_DESCRIBE::matchEntire) ?: return null
    val (tag, commits, hash) = match.destructured
    return GitTag(tag, commits.toInt(), hash)
}

/**
 * `git describe` for the Android release version of a linked checkout. A value source, so it runs when a task needs
 * the version (never just to configure), and the configuration cache reruns it on reuse.
 */
abstract class GitDescribeSource : ValueSource<String, GitDescribeSource.Parameters> {
    interface Parameters : ValueSourceParameters {
        val repositoryRoot: DirectoryProperty
        val tagFilter: Property<String>
    }

    override fun obtain(): String? = gitDescribe(parameters.repositoryRoot.get().asFile, parameters.tagFilter.orNull)
}

/** An app-versioning customizer: what `overrideVersionCode` / `overrideVersionName` store. */
typealias VersionCustomizer<T> = (GitTag, ProviderFactory, VariantInfo) -> T

/**
 * The version code customizer an app's `appVersioning { }` ended up with: SAGE's standard one unless the app set
 * its own. The plugin keeps it in an internal property; this reads it the way the plugin's own task does.
 */
internal fun AppVersioningExtension.versionCodeCustomizer(): VersionCustomizer<Int>? = customizer("Code")

internal fun AppVersioningExtension.versionNameCustomizer(): VersionCustomizer<String>? = customizer("Name")

@Suppress("UNCHECKED_CAST")
private fun <T> AppVersioningExtension.customizer(kind: String): VersionCustomizer<T>? {
    val getter = javaClass.methods.single { it.name == "getKotlinVersion${kind}Customizer\$app_versioning" }
    return (getter.invoke(this) as Property<*>).orNull as VersionCustomizer<T>?
}

/** A variant's version code and name, as lazy providers. */
class VariantVersion(val code: Provider<Int>, val name: Provider<String>)

/**
 * The version of [variant] from [describe], computed exactly as the plugin's task would: [code] and [name] called
 * with the [GitTag] it would read, and with no tag the plugin's fallbacks (code 0, empty name). A release ([release])
 * whose code is that fallback fails as on the plugin path ([checkReleaseVersionCode]), and a customizer that
 * throws (a code the layout can't pack) fails the build. All of it happens when a task reads the providers, never
 * at configuration, so tasks that don't need the version still run.
 */
fun releaseVersionFromDescribe(
    describe: Provider<String>,
    providers: ProviderFactory,
    code: VersionCustomizer<Int>?,
    name: VersionCustomizer<String>?,
    variant: VariantInfo,
    release: Boolean,
): VariantVersion {
    val output = describe.orElse("")
    val variantName = variant.variantName
    return VariantVersion(
        code = output.map { text ->
            val value = gitTagFromDescribe(text)?.let { tag -> requireCustomizer(code, "Code")(tag, providers, variant) }
                ?: GenerateAppVersionInfo.VERSION_CODE_FALLBACK
            if (release) checkReleaseVersionCode(value, variantName) else value
        },
        name = output.map { text ->
            gitTagFromDescribe(text)?.let { tag -> requireCustomizer(name, "Name")(tag, providers, variant) }
                ?: GenerateAppVersionInfo.VERSION_NAME_FALLBACK
        },
    )
}

private fun <T> requireCustomizer(customizer: VersionCustomizer<T>?, kind: String): VersionCustomizer<T> =
    requireNotNull(customizer) {
        "This checkout's .git is not a directory (a linked worktree), so SAGE versions the build instead of the " +
            "app-versioning plugin, and it needs a Kotlin overrideVersion$kind { } in appVersioning { }."
    }

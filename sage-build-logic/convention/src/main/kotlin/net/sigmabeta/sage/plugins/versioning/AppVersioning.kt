package net.sigmabeta.sage.plugins.versioning

import org.gradle.api.provider.ProviderFactory

/**
 * The git and Gradle side of app versioning: what the app-versioning plugin's `overrideVersionCode` and
 * `overrideVersionName` lambdas call. The arithmetic is [calculateVersionCode].
 *
 * Call these inside the lambdas and build the [VersionLayout] there too. A layout built at script level
 * would make the lambda capture the whole build script, which Gradle can't serialize for the
 * configuration cache.
 */
object AppVersioning {
    /**
     * The version code for the latest tag [rawTagName], with [commitsSinceLatestTag] commits after it. When
     * [layout] counts from the line start, asks git (through [providers], so Gradle tracks it) for the first
     * tag of the release line merged into HEAD, and how many commits lie after it.
     */
    fun versionCode(
        layout: VersionLayout,
        rawTagName: String,
        commitsSinceLatestTag: Int,
        providers: ProviderFactory,
        env: (String) -> String? = { System.getenv(it) },
    ): Int {
        println("Generating version code. Git tag: $rawTagName")
        val sinceLineStart = when (layout.counting) {
            CommitCounting.FromLatestTag -> null
            CommitCounting.FromLineStart -> commitsSinceLineStart(layout, rawTagName, providers)
        }
        val code = calculateVersionCode(layout, VersionInputs(rawTagName, commitsSinceLatestTag, sinceLineStart, env))
        code.components.forEach { (name, value) -> println("Version component $name: $value") }
        return code.value
    }

    fun versionName(rawTagName: String, commitsSinceLatestTag: Int): String =
        calculateVersionName(rawTagName, commitsSinceLatestTag)

    private fun commitsSinceLineStart(layout: VersionLayout, rawTagName: String, providers: ProviderFactory): Int? {
        val patterns = lineStartTagPatterns(layout, rawTagName)
        val lineStartTag = firstListedTag(
            providers.exec {
                commandLine(listOf("git", "tag", "--merged", "HEAD", "--sort=creatordate", "--list") + patterns)
            }.standardOutput.asText.get(),
        ) ?: return null

        return providers.exec {
            commandLine("git", "rev-list", "--count", "$lineStartTag..HEAD")
        }.standardOutput.asText.get().trim().toInt()
    }
}

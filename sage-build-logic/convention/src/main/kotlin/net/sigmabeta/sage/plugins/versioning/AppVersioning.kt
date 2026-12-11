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
     * The branch variables of the standard layout, first non-blank wins. `SAGE_BRANCH` is for a workflow that
     * runs on another workflow's behalf (`workflow_run`), where `GITHUB_REF_NAME` names the default branch
     * rather than the one being released; a plain push needs neither set by hand.
     */
    val STANDARD_BRANCH_VARIABLES: List<String> = listOf("SAGE_BRANCH", "GITHUB_REF_NAME")

    /**
     * Every SAGE app's version code layout, on every platform. Tags read leniently as
     * `<major>[.<minor>[.<patch>]][-<label>]`; least significant first, the code packs:
     *
     * | Component | Capacity | Values |
     * |---|---|---|
     * | branch | 10 | `release` 9, `beta` 8, anything else (tags, PRs, local builds) 7 |
     * | platform | 10 | [AppPlatform.digit]: Android 1, desktop 2, web 3 |
     * | commits since the latest tag | 100 | 0–99; a hundredth commit past a tag fails the build |
     * | pre-release | 100 | `alphaNN` 0–29, `betaNN` 30–69, `rcNN` 70–98, final release 99 |
     * | patch | 10 | |
     * | minor | 10 | |
     * | major | 21 | what the Play maximum leaves |
     *
     * Published codes must never go down, so this layout is frozen: `StandardLayoutTest` pins the codes of the
     * tags already published with it. A release is now built only on a strict `X.Y.Z` tag ([checkReleaseTag]), so a
     * new release always takes pre-release 99 and commits 0; the other values stay for the codes already published.
     */
    fun standardLayout(platform: AppPlatform): VersionLayout = VersionLayout(
        minorCapacity = 10,
        patchCapacity = 10,
        // Every alpha ranks below every beta, every beta below every rc, and every rc below the final release
        // of the same x.y.z: Android refuses to install a lower versionCode over a higher one.
        prerelease = PrereleaseTier(
            capacity = 100,
            bands = listOf(
                PrereleaseBand("alpha", first = 0, endExclusive = 30),
                PrereleaseBand("beta", first = 30, endExclusive = 70),
                PrereleaseBand("rc", first = 70, endExclusive = 99),
            ),
        ),
        commitCapacity = 100,
        platform = platform.digit,
        platformCapacity = 10,
        branchCapacity = 10,
        tagParsing = TagParsing.Lenient,
        // A new tag of a line always takes a higher pre-release slot, which outranks any commit count, so
        // counting from the latest tag never lowers the code within a line.
        counting = CommitCounting.FromLatestTag,
        branches = BranchRules(
            variables = STANDARD_BRANCH_VARIABLES,
            codes = mapOf("release" to 9, "beta" to 8),
            default = 7,
        ),
    )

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

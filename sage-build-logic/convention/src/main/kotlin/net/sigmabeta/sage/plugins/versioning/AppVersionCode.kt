package net.sigmabeta.sage.plugins.versioning

/** The largest version code Google Play accepts. */
const val PLAY_MAX_VERSION_CODE = 2_100_000_000

/** How a tag is read into its numbers. */
enum class TagParsing {
    /**
     * `<major>[.<minor>[.<patch>]][-<label>]`, anything unreadable counting as 0 (so a tag that is no
     * version at all reads as the final release 0.0.0). The pre-release label is whatever follows the
     * first `-`.
     */
    Lenient,

    /** `<major>.<minor>.<patch>[-<suffix>]`; any other tag fails the build. The suffix is dropped. */
    Strict,
}

/** Which commits are counted into the code. */
enum class CommitCounting {
    /** The commits since the latest tag. */
    FromLatestTag,

    /**
     * The commits since the first tag of the release line (`major.minor.patch` and its pre-releases), or
     * since the latest tag when the line has none. A pre-release tag cut inside the line can't lower the
     * code, which the latest-tag count does.
     */
    FromLineStart,
}

/** The pre-release slots `first until endExclusive` of a tier, taken by labels `<label>NN`: `<label>0` is `first`. */
data class PrereleaseBand(val label: String, val first: Int, val endExclusive: Int)

/**
 * A tier of the code between the commit count and the patch, one value per pre-release stage. A final
 * release takes the slot above every band, `capacity - 1`, so it outranks all pre-releases of its version.
 */
data class PrereleaseTier(val capacity: Int, val bands: List<PrereleaseBand>) {
    val finalReleaseSlot: Int get() = capacity - 1

    /** The slot of a pre-release [label] (`beta07`), or the final release's for a null one. */
    fun slot(label: String?): Int {
        if (label == null) return finalReleaseSlot

        val stage = label.takeWhile(Char::isLetter).lowercase()
        val number = label.drop(stage.length).toIntOrNull() ?: 0
        val band = bands.firstOrNull { it.label == stage }
            ?: throw IllegalArgumentException(
                "Unknown pre-release label '$label' — expected ${bands.joinToString(", ") { "${it.label}NN" }}.",
            )

        val slot = band.first + number
        require(slot in band.first until band.endExclusive) {
            "Pre-release '$label' overflows the ${band.label} band " +
                "(max ${band.label}${band.endExclusive - band.first - 1})."
        }
        return slot
    }
}

/**
 * Which branch a build is for, from the first non-blank of [variables] (in order): its [codes] entry, else
 * [default]. No variable set is a local build.
 */
data class BranchRules(val variables: List<String>, val codes: Map<String, Int>, val default: Int) {
    fun code(env: (String) -> String?): Int {
        val branch = variables.firstNotNullOfOrNull { name -> env(name)?.takeIf { it.isNotBlank() } }
        return codes[branch] ?: default
    }
}

/**
 * How an app packs its version into an Int code: components in place-value slots, least significant first —
 * branch, platform, commit count, the optional pre-release tier, patch, minor, major. Each slot's weight is
 * the product of the capacities below it, so a component under its capacity can't reach the next one.
 * The major takes what the Play maximum leaves above the lower components.
 *
 * Capacities are exclusive: a component takes `0 until capacity`. Published codes must never go down, so an
 * app keeps its layout once it ships one.
 */
data class VersionLayout(
    val minorCapacity: Int,
    val patchCapacity: Int,
    /** Null: no pre-release tier; a tag's pre-release suffix doesn't change the code. */
    val prerelease: PrereleaseTier?,
    val commitCapacity: Int,
    val platform: Int,
    val platformCapacity: Int,
    val branchCapacity: Int,
    val tagParsing: TagParsing,
    val counting: CommitCounting,
    val branches: BranchRules,
) {
    internal val platformWeight: Long = branchCapacity.toLong()
    internal val commitWeight: Long = platformWeight * platformCapacity
    internal val prereleaseWeight: Long = commitWeight * commitCapacity
    internal val patchWeight: Long = prereleaseWeight * (prerelease?.capacity ?: 1)
    internal val minorWeight: Long = patchWeight * patchCapacity
    internal val majorWeight: Long = minorWeight * minorCapacity

    /** How many majors fit under the Play maximum: a major takes `0 until majorCapacity`. */
    val majorCapacity: Int = (PLAY_MAX_VERSION_CODE / majorWeight).toInt()

    init {
        require(majorWeight in 1..PLAY_MAX_VERSION_CODE) {
            "The components below the major span $majorWeight codes, which leaves no room for a major " +
                "under the Play maximum of $PLAY_MAX_VERSION_CODE."
        }
    }
}

/** What the build knows when it computes a version code. */
class VersionInputs(
    /** The latest tag, as the app-versioning plugin reports it. */
    val rawTagName: String,
    val commitsSinceLatestTag: Int,
    /** The commits since the first tag of the release line; null when the line has none. */
    val commitsSinceLineStart: Int? = null,
    /** Looks up an environment variable. */
    val env: (String) -> String?,
)

/** A computed version code with the value of each component, most significant first. */
class VersionCode(val value: Int, val components: List<Pair<String, Int>>)

internal class ParsedTag(val major: Int, val minor: Int, val patch: Int, val prereleaseLabel: String?)

internal fun parseTag(layout: VersionLayout, rawTagName: String): ParsedTag = when (layout.tagParsing) {
    TagParsing.Lenient -> {
        val (numberPart, label) = rawTagName.split('-', limit = 2).let { it[0] to it.getOrNull(1) }
        val segments = numberPart.split('.')
        ParsedTag(
            major = segments.getOrNull(0)?.toIntOrNull() ?: 0,
            minor = segments.getOrNull(1)?.toIntOrNull() ?: 0,
            patch = segments.getOrNull(2)?.toIntOrNull() ?: 0,
            prereleaseLabel = label,
        )
    }

    TagParsing.Strict -> {
        val segments = rawTagName.split('.')
        fun number(index: Int, text: String?): Int = text?.toIntOrNull()
            ?: throw IllegalArgumentException(
                "Tag '$rawTagName' is not <major>.<minor>.<patch>[-suffix]: " +
                    "its ${listOf("major", "minor", "patch")[index]} is ${text?.let { "'$it'" } ?: "missing"}.",
            )
        ParsedTag(
            major = number(0, segments.getOrNull(0)),
            minor = number(1, segments.getOrNull(1)),
            patch = number(2, segments.getOrNull(2)?.substringBefore('-')),
            prereleaseLabel = rawTagName.substringAfter('-', "").takeIf { '-' in rawTagName },
        )
    }
}

/**
 * The `git tag --list` patterns that find the tags of the release line [rawTagName] belongs to: the bare
 * `major.minor.patch` and its pre-releases. Built from the parsed numbers, so `02.2.0` finds `2.2.0`.
 */
fun lineStartTagPatterns(layout: VersionLayout, rawTagName: String): List<String> {
    val tag = parseTag(layout, rawTagName)
    val prefix = "${tag.major}.${tag.minor}.${tag.patch}"
    return listOf(prefix, "$prefix-*")
}

/** The first tag of `git tag --list` output (sorted oldest first), or null if it lists none. */
fun firstListedTag(gitOutput: String): String? = gitOutput.lines().firstOrNull { it.isNotBlank() }

/**
 * The version code of [inputs] under [layout]. Fails with an [IllegalArgumentException] naming the
 * component when one doesn't fit its capacity, the tag can't be read, or the code would pass the Play
 * maximum.
 */
fun calculateVersionCode(layout: VersionLayout, inputs: VersionInputs): VersionCode {
    val tag = parseTag(layout, inputs.rawTagName)
    val prerelease = layout.prerelease?.slot(tag.prereleaseLabel)
    val commits = when (layout.counting) {
        CommitCounting.FromLatestTag -> inputs.commitsSinceLatestTag
        CommitCounting.FromLineStart -> inputs.commitsSinceLineStart ?: inputs.commitsSinceLatestTag
    }
    val branch = layout.branches.code(inputs.env)

    // Most significant first; a pair is (name, value, capacity, weight).
    val parts = buildList {
        add(Part("Major", tag.major, layout.majorCapacity, layout.majorWeight))
        add(Part("Minor", tag.minor, layout.minorCapacity, layout.minorWeight))
        add(Part("Patch", tag.patch, layout.patchCapacity, layout.patchWeight))
        if (prerelease != null) {
            add(Part("Prerelease", prerelease, layout.prerelease!!.capacity, layout.prereleaseWeight))
        }
        add(Part("Commit count", commits, layout.commitCapacity, layout.commitWeight))
        add(Part("Platform type", layout.platform, layout.platformCapacity, layout.platformWeight))
        add(Part("Branch", branch, layout.branchCapacity, 1))
    }
    parts.forEach { part ->
        require(part.value in 0 until part.capacity) {
            "${part.name} value ${part.value} is outside the allowed range [0, ${part.capacity}): " +
                "it would run into the next component of the version code."
        }
    }

    val total = parts.sumOf { it.value * it.weight }
    check(total <= PLAY_MAX_VERSION_CODE) { "Version code $total passes the Play maximum of $PLAY_MAX_VERSION_CODE." }
    return VersionCode(total.toInt(), parts.map { it.name to it.value })
}

private class Part(val name: String, val value: Int, val capacity: Int, val weight: Long)

/** The version name: the raw tag and the commits since the latest tag. */
fun calculateVersionName(rawTagName: String, commitsSinceLatestTag: Int): String =
    "$rawTagName.$commitsSinceLatestTag"

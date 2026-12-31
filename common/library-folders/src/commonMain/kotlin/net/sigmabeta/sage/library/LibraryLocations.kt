package net.sigmabeta.sage.library

/**
 * Two configured library locations that name the same folder, or one that contains the other. [first] is the location
 * configured earlier.
 */
data class LibraryLocationOverlap(
    val first: String,
    val second: String,
)

/**
 * The disjointness rule for library locations.
 *
 * A [LibraryFolderSource] walks every location independently. When one contains another, or the same one is configured
 * twice, the shared folders are reported more than once in a single walk, so an app would import their files twice, or
 * have two readers race over one folder. The configuration is refused instead.
 *
 * The comparison is by path segment, not string prefix: `/files/A` contains `/files/A/Sub` but not `/files/A2`.
 * Trailing and repeated separators, and `/` versus `\`, are ignored. A caller whose paths may not be normalized (`.`,
 * `..`, symlinks, case aliases) canonicalizes them first, as [LocalLibraryFolderSource] does.
 */
object LibraryLocations {

    /**
     * The first overlapping pair in [identifiers], in configuration order, or null when every location is disjoint.
     * [comparisonKey] maps an identifier to the value compared, such as its canonical path. The pair returned holds the
     * identifiers as configured.
     */
    fun firstOverlap(
        identifiers: List<String>,
        comparisonKey: (String) -> String = { it },
    ): LibraryLocationOverlap? {
        val keys = identifiers.map(comparisonKey)
        for (first in identifiers.indices) {
            for (second in first + 1 until identifiers.size) {
                if (overlaps(keys[first], keys[second])) {
                    return LibraryLocationOverlap(identifiers[first], identifiers[second])
                }
            }
        }
        return null
    }

    /** True when [first] is [second], contains it, or is contained by it. */
    fun overlaps(first: String, second: String): Boolean {
        val firstSegments = segmentsOf(first)
        val secondSegments = segmentsOf(second)
        val shared = minOf(firstSegments.size, secondSegments.size)
        return firstSegments.subList(0, shared) == secondSegments.subList(0, shared)
    }

    // Absolute paths only. The leading separator gives an empty first segment, dropped so it can't hide a mismatch.
    private fun segmentsOf(path: String): List<String> =
        path.split('/', '\\').filter { it.isNotEmpty() }
}

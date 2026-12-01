package net.sigmabeta.sage.plugins.versioning

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A layout with a pre-release tier of alpha, beta and rc bands, counting from the latest tag. */
val bandedLayout = VersionLayout(
    minorCapacity = 10,
    patchCapacity = 10,
    prerelease = PrereleaseTier(
        capacity = 100,
        bands = listOf(
            PrereleaseBand("alpha", first = 0, endExclusive = 30),
            PrereleaseBand("beta", first = 30, endExclusive = 70),
            PrereleaseBand("rc", first = 70, endExclusive = 99),
        ),
    ),
    commitCapacity = 100,
    platform = 1,
    platformCapacity = 10,
    branchCapacity = 10,
    tagParsing = TagParsing.Lenient,
    counting = CommitCounting.FromLatestTag,
    branches = BranchRules(
        variables = listOf("REF_NAME"),
        codes = mapOf("release" to 9, "beta" to 8),
        default = 7,
    ),
)

/** A layout with no pre-release tier, counting from the first tag of the release line. */
val suffixlessLayout = VersionLayout(
    minorCapacity = 10,
    patchCapacity = 100,
    prerelease = null,
    commitCapacity = 100,
    platform = 1,
    platformCapacity = 10,
    branchCapacity = 10,
    tagParsing = TagParsing.Strict,
    counting = CommitCounting.FromLineStart,
    branches = BranchRules(
        variables = listOf("RELEASE_BRANCH", "REF_NAME", "LEGACY_BRANCH"),
        codes = mapOf("release" to 9, "beta" to 8),
        default = 7,
    ),
)

class AppVersionCodeTest {
    private fun code(
        layout: VersionLayout,
        tag: String,
        sinceLatest: Int = 0,
        sinceLineStart: Int? = null,
        env: Map<String, String> = emptyMap(),
    ): Int = calculateVersionCode(layout, VersionInputs(tag, sinceLatest, sinceLineStart, env::get)).value

    private fun assertCases(layout: VersionLayout, cases: List<CodeCase>, variable: String) {
        val wrong = cases.mapNotNull { case ->
            val env = case.branch?.let { mapOf(variable to it) }.orEmpty()
            val actual = try {
                code(layout, case.tag, case.sinceLatest, case.sinceLineStart, env)
            } catch (_: IllegalArgumentException) {
                null
            }
            if (actual == case.expected) null else "$case -> $actual"
        }
        assertTrue(wrong.isEmpty(), "Mismatches:\n" + wrong.joinToString("\n"))
    }

    // --- Both layouts reproduce the codes their original logic computed -------------------------

    @Test
    fun `a banded layout gives every real tag the code it always had`() =
        assertCases(bandedLayout, bandedLayoutRealTagCases, "REF_NAME")

    @Test
    fun `a banded layout reads other and malformed tags as it always did`() =
        assertCases(bandedLayout, bandedLayoutOtherTagCases, "REF_NAME")

    @Test
    fun `a banded layout accepts commit counts up to capacity minus one and rejects the rest`() =
        assertCases(bandedLayout, bandedLayoutCountCases, "REF_NAME")

    @Test
    fun `a banded layout reads the branch from its one variable`() =
        assertCases(bandedLayout, bandedLayoutBranchCases, "REF_NAME")

    @Test
    fun `a suffixless layout gives every real tag the code it always had`() =
        assertCases(suffixlessLayout, suffixlessLayoutRealTagCases, "RELEASE_BRANCH")

    @Test
    fun `a suffixless layout reads other and malformed tags as it always did`() =
        assertCases(suffixlessLayout, suffixlessLayoutOtherTagCases, "RELEASE_BRANCH")

    @Test
    fun `a suffixless layout accepts commit counts up to capacity minus one and rejects the rest`() =
        assertCases(suffixlessLayout, suffixlessLayoutCountCases, "RELEASE_BRANCH")

    // --- Pre-release bands ----------------------------------------------------------------------

    @Test
    fun `every alpha ranks below every beta, every beta below every rc, every rc below the final release`() {
        val top = mapOf(
            "alpha" to code(bandedLayout, "3.0.0-alpha29"),
            "beta" to code(bandedLayout, "3.0.0-beta39"),
            "rc" to code(bandedLayout, "3.0.0-rc28"),
            "final" to code(bandedLayout, "3.0.0"),
        )
        val bottom = mapOf(
            "alpha" to code(bandedLayout, "3.0.0-alpha"),
            "beta" to code(bandedLayout, "3.0.0-beta"),
            "rc" to code(bandedLayout, "3.0.0-rc"),
        )
        assertTrue(top.getValue("alpha") < bottom.getValue("beta"))
        assertTrue(top.getValue("beta") < bottom.getValue("rc"))
        assertTrue(top.getValue("rc") < top.getValue("final"))
    }

    @Test
    fun `a pre-release number past the end of its band fails and says which band`() {
        val message = assertFailsWith<IllegalArgumentException> { code(bandedLayout, "3.0.0-beta40") }.message.orEmpty()
        assertTrue("beta" in message && "beta40" in message && "beta39" in message, message)
    }

    @Test
    fun `an unknown pre-release label fails and says what is expected`() {
        val message = assertFailsWith<IllegalArgumentException> { code(bandedLayout, "3.0.0-gamma1") }.message.orEmpty()
        assertTrue("gamma1" in message && "alpha" in message && "rc" in message, message)
    }

    // --- Overflow -------------------------------------------------------------------------------

    @Test
    fun `a component at its capacity fails the build, naming the component, its value and its capacity`() {
        val message = assertFailsWith<IllegalArgumentException> { code(bandedLayout, "3.0.0", sinceLatest = 100) }.message.orEmpty()
        assertTrue("Commit count" in message && "100" in message, message)

        val minor = assertFailsWith<IllegalArgumentException> { code(bandedLayout, "3.10.0") }.message.orEmpty()
        assertTrue("Minor" in minor && "10" in minor, minor)
    }

    @Test
    fun `a negative component fails the build`() {
        assertFailsWith<IllegalArgumentException> { code(suffixlessLayout, "1.-1.0") }
        assertFailsWith<IllegalArgumentException> { code(bandedLayout, "3.0.0", sinceLatest = -1) }
    }

    @Test
    fun `values the original suffixless logic accepted without complaint now fail the build`() {
        // Original codes, for the record: 210.0.0 -> 2_100_000_017 and 214.0.0 -> 2_140_000_017 (over the Play
        // maximum, which Play rejects at upload), 215.0.0 -> -2_144_967_279 and 300.0.0 -> -1_294_967_279 (Int
        // overflow), -1.0.0 -> -9_999_983 and 1.-1.0 -> 9_000_017 (negative components), and a line-start count of
        // -1 -> 21_999_917. None was ever published.
        for (tag in listOf("210.0.0", "214.0.0", "215.0.0", "300.0.0", "-1.0.0", "1.-1.0")) {
            assertFailsWith<IllegalArgumentException>(tag) { code(suffixlessLayout, tag) }
        }
        assertFailsWith<IllegalArgumentException> { code(suffixlessLayout, "2.2.0", sinceLineStart = -1) }
    }

    // --- The Play maximum -----------------------------------------------------------------------

    @Test
    fun `the largest code of each layout stays under the Play maximum`() {
        assertEquals(2_099_999_919, code(bandedLayout, "20.9.9", sinceLatest = 99, env = mapOf("REF_NAME" to "release")))
        assertEquals(
            2_099_999_919,
            code(suffixlessLayout, "209.9.99", sinceLineStart = 99, env = mapOf("RELEASE_BRANCH" to "release")),
        )
        assertTrue(2_099_999_919 <= PLAY_MAX_VERSION_CODE)
    }

    @Test
    fun `a major version whose code would pass the Play maximum fails the build`() {
        val banded = assertFailsWith<IllegalArgumentException> { code(bandedLayout, "21.0.0") }.message.orEmpty()
        assertTrue("Major" in banded && "21" in banded, banded)

        val suffixless = assertFailsWith<IllegalArgumentException> { code(suffixlessLayout, "210.0.0") }.message.orEmpty()
        assertTrue("Major" in suffixless && "210" in suffixless, suffixless)

        // Past Int.MAX_VALUE the original arithmetic wrapped to a negative code; here it can't.
        assertFailsWith<IllegalArgumentException> { code(suffixlessLayout, "215.0.0") }
    }

    @Test
    fun `the major capacity is what the Play maximum leaves above the lower components`() {
        assertEquals(21, bandedLayout.majorCapacity)
        assertEquals(210, suffixlessLayout.majorCapacity)
    }

    @Test
    fun `a layout whose lower components alone pass the Play maximum is rejected`() {
        assertFailsWith<IllegalArgumentException> {
            bandedLayout.copy(commitCapacity = 100_000, patchCapacity = 1_000)
        }
    }

    // --- Counting methods -----------------------------------------------------------------------

    @Test
    fun `counting from the latest tag uses the count since the latest tag and ignores the line start`() {
        assertEquals(
            code(suffixlessLayout.copy(counting = CommitCounting.FromLatestTag), "2.2.0", sinceLatest = 5),
            code(suffixlessLayout.copy(counting = CommitCounting.FromLatestTag), "2.2.0", sinceLatest = 5, sinceLineStart = 40),
        )
        assertEquals(22_000_517, code(suffixlessLayout.copy(counting = CommitCounting.FromLatestTag), "2.2.0", sinceLatest = 5))
    }

    @Test
    fun `counting from the line start uses that count, and falls back to the latest tag without one`() {
        assertEquals(22_004_017, code(suffixlessLayout, "2.2.0", sinceLatest = 5, sinceLineStart = 40))
        assertEquals(22_000_517, code(suffixlessLayout, "2.2.0", sinceLatest = 5, sinceLineStart = null))
    }

    @Test
    fun `a pre-release tag resetting the count lowers the code when counting from the latest tag and not from the line start`() {
        val latestTag = suffixlessLayout.copy(counting = CommitCounting.FromLatestTag)

        // 33 commits after the alpha tag; then the beta tag is cut, and 2 commits after it.
        val alphaLatest = code(latestTag, "2.2.0-alpha", sinceLatest = 33)
        val betaLatest = code(latestTag, "2.2.0-beta01", sinceLatest = 2)
        assertTrue(betaLatest < alphaLatest, "counting from the latest tag: $betaLatest should be below $alphaLatest")

        val alphaLine = code(suffixlessLayout, "2.2.0-alpha", sinceLatest = 33, sinceLineStart = 33)
        val betaLine = code(suffixlessLayout, "2.2.0-beta01", sinceLatest = 2, sinceLineStart = 35)
        assertTrue(betaLine > alphaLine, "counting from the line start: $betaLine should be above $alphaLine")
    }

    @Test
    fun `the real alpha, beta and final tags of a release line only ever raise the code when counting from the line start`() {
        val alpha = code(suffixlessLayout, "2.2.0-alpha", sinceLatest = 0, sinceLineStart = 0)
        val beta = code(suffixlessLayout, "2.2.0-beta01", sinceLatest = 0, sinceLineStart = 34)
        val final = code(suffixlessLayout, "2.2.0", sinceLatest = 0, sinceLineStart = 38)
        assertEquals(listOf(22_000_017, 22_003_417, 22_003_817), listOf(alpha, beta, final))
    }

    // --- Branch variables -----------------------------------------------------------------------

    @Test
    fun `a banded layout reads only its own variable`() {
        // A workflow_run build names the branch in another variable and the default branch in the ref.
        val workflowRun = mapOf("RELEASE_BRANCH" to "release", "REF_NAME" to "main")
        assertEquals(300_990_017, code(bandedLayout, "3.0.0", env = workflowRun))
    }

    @Test
    fun `branch variables are read in order, skipping blank ones`() {
        fun branchOf(env: Map<String, String>) = code(suffixlessLayout, "2.2.0", env = env) - 22_000_010

        // push: the ref names the branch.
        assertEquals(9, branchOf(mapOf("REF_NAME" to "release")))
        assertEquals(8, branchOf(mapOf("REF_NAME" to "beta")))
        // push of a tag, and pull_request ("<n>/merge"): not a release branch.
        assertEquals(7, branchOf(mapOf("REF_NAME" to "2.2.0")))
        assertEquals(7, branchOf(mapOf("REF_NAME" to "12/merge")))
        // workflow_run: the ref is the default branch, the dedicated variable the branch being released.
        assertEquals(9, branchOf(mapOf("RELEASE_BRANCH" to "release", "REF_NAME" to "main")))
        assertEquals(8, branchOf(mapOf("RELEASE_BRANCH" to "beta", "REF_NAME" to "main")))
        // A blank variable is skipped.
        assertEquals(8, branchOf(mapOf("RELEASE_BRANCH" to "  ", "REF_NAME" to "beta")))
        // The legacy variable comes last.
        assertEquals(9, branchOf(mapOf("LEGACY_BRANCH" to "release")))
        assertEquals(8, branchOf(mapOf("REF_NAME" to "beta", "LEGACY_BRANCH" to "release")))
        // Nothing set: a local build.
        assertEquals(7, branchOf(emptyMap()))
    }

    // --- Names and git glue helpers -------------------------------------------------------------

    @Test
    fun `the version name is the raw tag and the commits since the latest tag`() {
        assertEquals("2.2.0-beta01.2", calculateVersionName("2.2.0-beta01", commitsSinceLatestTag = 2))
        assertEquals("3.0.0.0", calculateVersionName("3.0.0", commitsSinceLatestTag = 0))
        assertEquals(".0", calculateVersionName("", commitsSinceLatestTag = 0))
    }

    @Test
    fun `the line start is searched for with the parsed numbers, the bare tag and its pre-releases`() {
        assertEquals(listOf("2.2.0", "2.2.0-*"), lineStartTagPatterns(suffixlessLayout, "2.2.0-beta01"))
        assertEquals(listOf("2.2.0", "2.2.0-*"), lineStartTagPatterns(suffixlessLayout, "02.2.0"))
    }

    @Test
    fun `the line start is the first listed tag, past blank lines`() {
        assertEquals("2.2.0-alpha", firstListedTag("\n2.2.0-alpha\n2.2.0-beta01\n2.2.0\n"))
        assertNull(firstListedTag(""))
        assertNull(firstListedTag("\n  \n"))
    }

    @Test
    fun `a strict layout names the tag it could not read`() {
        for (tag in listOf("", "prerelease", "1.4", "1.4.x")) {
            val message = assertFailsWith<IllegalArgumentException> { code(suffixlessLayout, tag) }.message.orEmpty()
            assertTrue("'$tag'" in message, message)
        }
    }
}

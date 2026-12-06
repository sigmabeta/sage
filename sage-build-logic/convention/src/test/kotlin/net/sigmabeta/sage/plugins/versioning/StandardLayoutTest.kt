package net.sigmabeta.sage.plugins.versioning

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/**
 * Pins [AppVersioning.standardLayout] to the codes already published with it. The layout came from an app that
 * shipped it before it moved into SAGE; every expected value below was produced by that app's original build
 * script, in a full clone tagged with that name at HEAD (0 commits since the tag) and at HEAD~3 (13 commits,
 * merges included), under each GITHUB_REF_NAME a build sees: unset (local and PR builds), the beta and release
 * branches, and the tag itself (a tag push, which is what publishes a release). If one of these changes, a
 * published code moved: the layout is frozen.
 */
class StandardLayoutTest {
    private data class Case(val tag: String, val commits: Int, val refName: String?, val code: Int, val name: String)

    private val pastTags = listOf(
        Case("prerelease", 0, null, 990017, "prerelease.0"),
        Case("prerelease", 0, "beta", 990018, "prerelease.0"),
        Case("prerelease", 0, "release", 990019, "prerelease.0"),
        Case("prerelease", 0, "prerelease", 990017, "prerelease.0"),
        Case("prerelease", 13, null, 991317, "prerelease.13"),
        Case("1.0.0", 0, null, 100990017, "1.0.0.0"),
        Case("1.0.0", 0, "beta", 100990018, "1.0.0.0"),
        Case("1.0.0", 0, "release", 100990019, "1.0.0.0"),
        Case("1.0.0", 0, "1.0.0", 100990017, "1.0.0.0"),
        Case("1.0.0", 13, null, 100991317, "1.0.0.13"),
        Case("2.0.0", 0, null, 200990017, "2.0.0.0"),
        Case("2.0.0", 0, "beta", 200990018, "2.0.0.0"),
        Case("2.0.0", 0, "release", 200990019, "2.0.0.0"),
        Case("2.0.0", 0, "2.0.0", 200990017, "2.0.0.0"),
        Case("2.0.0", 13, null, 200991317, "2.0.0.13"),
        Case("2.1.0", 0, null, 210990017, "2.1.0.0"),
        Case("2.1.0", 0, "beta", 210990018, "2.1.0.0"),
        Case("2.1.0", 0, "release", 210990019, "2.1.0.0"),
        Case("2.1.0", 0, "2.1.0", 210990017, "2.1.0.0"),
        Case("2.1.0", 13, null, 210991317, "2.1.0.13"),
        Case("2.1.1", 0, null, 211990017, "2.1.1.0"),
        Case("2.1.1", 0, "beta", 211990018, "2.1.1.0"),
        Case("2.1.1", 0, "release", 211990019, "2.1.1.0"),
        Case("2.1.1", 0, "2.1.1", 211990017, "2.1.1.0"),
        Case("2.1.1", 13, null, 211991317, "2.1.1.13"),
        Case("3.0-alpha01", 0, null, 300010017, "3.0-alpha01.0"),
        Case("3.0-alpha01", 0, "beta", 300010018, "3.0-alpha01.0"),
        Case("3.0-alpha01", 0, "release", 300010019, "3.0-alpha01.0"),
        Case("3.0-alpha01", 0, "3.0-alpha01", 300010017, "3.0-alpha01.0"),
        Case("3.0-alpha01", 13, null, 300011317, "3.0-alpha01.13"),
        Case("3.0-alpha02", 0, null, 300020017, "3.0-alpha02.0"),
        Case("3.0-alpha02", 0, "beta", 300020018, "3.0-alpha02.0"),
        Case("3.0-alpha02", 0, "release", 300020019, "3.0-alpha02.0"),
        Case("3.0-alpha02", 0, "3.0-alpha02", 300020017, "3.0-alpha02.0"),
        Case("3.0-alpha02", 13, null, 300021317, "3.0-alpha02.13"),
        Case("3.0.0-beta03", 0, null, 300330017, "3.0.0-beta03.0"),
        Case("3.0.0-beta03", 0, "beta", 300330018, "3.0.0-beta03.0"),
        Case("3.0.0-beta03", 0, "release", 300330019, "3.0.0-beta03.0"),
        Case("3.0.0-beta03", 0, "3.0.0-beta03", 300330017, "3.0.0-beta03.0"),
        Case("3.0.0-beta03", 13, null, 300331317, "3.0.0-beta03.13"),
        Case("3.0.0-beta04", 0, null, 300340017, "3.0.0-beta04.0"),
        Case("3.0.0-beta04", 0, "beta", 300340018, "3.0.0-beta04.0"),
        Case("3.0.0-beta04", 0, "release", 300340019, "3.0.0-beta04.0"),
        Case("3.0.0-beta04", 0, "3.0.0-beta04", 300340017, "3.0.0-beta04.0"),
        Case("3.0.0-beta04", 13, null, 300341317, "3.0.0-beta04.13"),
        Case("3.0.0-beta05", 0, null, 300350017, "3.0.0-beta05.0"),
        Case("3.0.0-beta05", 0, "beta", 300350018, "3.0.0-beta05.0"),
        Case("3.0.0-beta05", 0, "release", 300350019, "3.0.0-beta05.0"),
        Case("3.0.0-beta05", 0, "3.0.0-beta05", 300350017, "3.0.0-beta05.0"),
        Case("3.0.0-beta05", 13, null, 300351317, "3.0.0-beta05.13"),
        Case("3.0.0-beta06", 0, null, 300360017, "3.0.0-beta06.0"),
        Case("3.0.0-beta06", 0, "beta", 300360018, "3.0.0-beta06.0"),
        Case("3.0.0-beta06", 0, "release", 300360019, "3.0.0-beta06.0"),
        Case("3.0.0-beta06", 0, "3.0.0-beta06", 300360017, "3.0.0-beta06.0"),
        Case("3.0.0-beta06", 13, null, 300361317, "3.0.0-beta06.13"),
        Case("3.0.0-beta07", 0, null, 300370017, "3.0.0-beta07.0"),
        Case("3.0.0-beta07", 0, "beta", 300370018, "3.0.0-beta07.0"),
        Case("3.0.0-beta07", 0, "release", 300370019, "3.0.0-beta07.0"),
        Case("3.0.0-beta07", 0, "3.0.0-beta07", 300370017, "3.0.0-beta07.0"),
        Case("3.0.0-beta07", 13, null, 300371317, "3.0.0-beta07.13"),
        Case("3.0.0-beta08", 0, null, 300380017, "3.0.0-beta08.0"),
        Case("3.0.0-beta08", 0, "beta", 300380018, "3.0.0-beta08.0"),
        Case("3.0.0-beta08", 0, "release", 300380019, "3.0.0-beta08.0"),
        Case("3.0.0-beta08", 0, "3.0.0-beta08", 300380017, "3.0.0-beta08.0"),
        Case("3.0.0-beta08", 13, null, 300381317, "3.0.0-beta08.13"),
        Case("3.0.0-beta09", 0, null, 300390017, "3.0.0-beta09.0"),
        Case("3.0.0-beta09", 0, "beta", 300390018, "3.0.0-beta09.0"),
        Case("3.0.0-beta09", 0, "release", 300390019, "3.0.0-beta09.0"),
        Case("3.0.0-beta09", 0, "3.0.0-beta09", 300390017, "3.0.0-beta09.0"),
        Case("3.0.0-beta09", 13, null, 300391317, "3.0.0-beta09.13"),
        Case("3.0.0-beta10", 0, null, 300400017, "3.0.0-beta10.0"),
        Case("3.0.0-beta10", 0, "beta", 300400018, "3.0.0-beta10.0"),
        Case("3.0.0-beta10", 0, "release", 300400019, "3.0.0-beta10.0"),
        Case("3.0.0-beta10", 0, "3.0.0-beta10", 300400017, "3.0.0-beta10.0"),
        Case("3.0.0-beta10", 13, null, 300401317, "3.0.0-beta10.13"),
        Case("3.0.0-beta11", 0, null, 300410017, "3.0.0-beta11.0"),
        Case("3.0.0-beta11", 0, "beta", 300410018, "3.0.0-beta11.0"),
        Case("3.0.0-beta11", 0, "release", 300410019, "3.0.0-beta11.0"),
        Case("3.0.0-beta11", 0, "3.0.0-beta11", 300410017, "3.0.0-beta11.0"),
        Case("3.0.0-beta11", 13, null, 300411317, "3.0.0-beta11.13"),
        Case("3.0.0-beta12", 0, null, 300420017, "3.0.0-beta12.0"),
        Case("3.0.0-beta12", 0, "beta", 300420018, "3.0.0-beta12.0"),
        Case("3.0.0-beta12", 0, "release", 300420019, "3.0.0-beta12.0"),
        Case("3.0.0-beta12", 0, "3.0.0-beta12", 300420017, "3.0.0-beta12.0"),
        Case("3.0.0-beta12", 13, null, 300421317, "3.0.0-beta12.13"),
        Case("3.0.0-beta13", 0, null, 300430017, "3.0.0-beta13.0"),
        Case("3.0.0-beta13", 0, "beta", 300430018, "3.0.0-beta13.0"),
        Case("3.0.0-beta13", 0, "release", 300430019, "3.0.0-beta13.0"),
        Case("3.0.0-beta13", 0, "3.0.0-beta13", 300430017, "3.0.0-beta13.0"),
        Case("3.0.0-beta13", 13, null, 300431317, "3.0.0-beta13.13"),
        Case("3.0.0-beta14", 0, null, 300440017, "3.0.0-beta14.0"),
        Case("3.0.0-beta14", 0, "beta", 300440018, "3.0.0-beta14.0"),
        Case("3.0.0-beta14", 0, "release", 300440019, "3.0.0-beta14.0"),
        Case("3.0.0-beta14", 0, "3.0.0-beta14", 300440017, "3.0.0-beta14.0"),
        Case("3.0.0-beta14", 13, null, 300441317, "3.0.0-beta14.13"),
        Case("3.0.0", 0, null, 300990017, "3.0.0.0"),
        Case("3.0.0", 0, "beta", 300990018, "3.0.0.0"),
        Case("3.0.0", 0, "release", 300990019, "3.0.0.0"),
        Case("3.0.0", 0, "3.0.0", 300990017, "3.0.0.0"),
        Case("3.0.0", 13, null, 300991317, "3.0.0.13"),
        Case("3.0.1-alpha", 0, null, 301000017, "3.0.1-alpha.0"),
        Case("3.0.1-alpha", 0, "beta", 301000018, "3.0.1-alpha.0"),
        Case("3.0.1-alpha", 0, "release", 301000019, "3.0.1-alpha.0"),
        Case("3.0.1-alpha", 0, "3.0.1-alpha", 301000017, "3.0.1-alpha.0"),
        Case("3.0.1-alpha", 13, null, 301001317, "3.0.1-alpha.13"),
        Case("3.0.1-beta01", 0, null, 301310017, "3.0.1-beta01.0"),
        Case("3.0.1-beta01", 0, "beta", 301310018, "3.0.1-beta01.0"),
        Case("3.0.1-beta01", 0, "release", 301310019, "3.0.1-beta01.0"),
        Case("3.0.1-beta01", 0, "3.0.1-beta01", 301310017, "3.0.1-beta01.0"),
        Case("3.0.1-beta01", 13, null, 301311317, "3.0.1-beta01.13"),
    )

    private val nextTags = listOf(
        Case("3.0.1-beta02", 0, null, 301320017, "3.0.1-beta02.0"),
        Case("3.0.1-beta02", 0, "beta", 301320018, "3.0.1-beta02.0"),
        Case("3.0.1-beta02", 0, "release", 301320019, "3.0.1-beta02.0"),
        Case("3.0.1-beta02", 0, "3.0.1-beta02", 301320017, "3.0.1-beta02.0"),
        Case("3.0.1-beta02", 13, null, 301321317, "3.0.1-beta02.13"),
        Case("3.0.1-rc01", 0, null, 301710017, "3.0.1-rc01.0"),
        Case("3.0.1-rc01", 0, "beta", 301710018, "3.0.1-rc01.0"),
        Case("3.0.1-rc01", 0, "release", 301710019, "3.0.1-rc01.0"),
        Case("3.0.1-rc01", 0, "3.0.1-rc01", 301710017, "3.0.1-rc01.0"),
        Case("3.0.1-rc01", 13, null, 301711317, "3.0.1-rc01.13"),
        Case("3.0.1", 0, null, 301990017, "3.0.1.0"),
        Case("3.0.1", 0, "beta", 301990018, "3.0.1.0"),
        Case("3.0.1", 0, "release", 301990019, "3.0.1.0"),
        Case("3.0.1", 0, "3.0.1", 301990017, "3.0.1.0"),
        Case("3.0.1", 13, null, 301991317, "3.0.1.13"),
        Case("3.0.2-alpha01", 0, null, 302010017, "3.0.2-alpha01.0"),
        Case("3.0.2-alpha01", 0, "beta", 302010018, "3.0.2-alpha01.0"),
        Case("3.0.2-alpha01", 0, "release", 302010019, "3.0.2-alpha01.0"),
        Case("3.0.2-alpha01", 0, "3.0.2-alpha01", 302010017, "3.0.2-alpha01.0"),
        Case("3.0.2-alpha01", 13, null, 302011317, "3.0.2-alpha01.13"),
        Case("3.1.0-alpha01", 0, null, 310010017, "3.1.0-alpha01.0"),
        Case("3.1.0-alpha01", 0, "beta", 310010018, "3.1.0-alpha01.0"),
        Case("3.1.0-alpha01", 0, "release", 310010019, "3.1.0-alpha01.0"),
        Case("3.1.0-alpha01", 0, "3.1.0-alpha01", 310010017, "3.1.0-alpha01.0"),
        Case("3.1.0-alpha01", 13, null, 310011317, "3.1.0-alpha01.13"),
        Case("3.1.0-beta01", 0, null, 310310017, "3.1.0-beta01.0"),
        Case("3.1.0-beta01", 0, "beta", 310310018, "3.1.0-beta01.0"),
        Case("3.1.0-beta01", 0, "release", 310310019, "3.1.0-beta01.0"),
        Case("3.1.0-beta01", 0, "3.1.0-beta01", 310310017, "3.1.0-beta01.0"),
        Case("3.1.0-beta01", 13, null, 310311317, "3.1.0-beta01.13"),
        Case("3.1.0-rc01", 0, null, 310710017, "3.1.0-rc01.0"),
        Case("3.1.0-rc01", 0, "beta", 310710018, "3.1.0-rc01.0"),
        Case("3.1.0-rc01", 0, "release", 310710019, "3.1.0-rc01.0"),
        Case("3.1.0-rc01", 0, "3.1.0-rc01", 310710017, "3.1.0-rc01.0"),
        Case("3.1.0-rc01", 13, null, 310711317, "3.1.0-rc01.13"),
        Case("3.1.0", 0, null, 310990017, "3.1.0.0"),
        Case("3.1.0", 0, "beta", 310990018, "3.1.0.0"),
        Case("3.1.0", 0, "release", 310990019, "3.1.0.0"),
        Case("3.1.0", 0, "3.1.0", 310990017, "3.1.0.0"),
        Case("3.1.0", 13, null, 310991317, "3.1.0.13"),
    )

    private val android = AppVersioning.standardLayout(AppPlatform.Android)

    private fun code(tag: String, commits: Int, refName: String?, sageBranch: String? = null): Int = calculateVersionCode(
        android,
        VersionInputs(
            tag,
            commits,
            env = { name ->
                when (name) {
                    "GITHUB_REF_NAME" -> refName
                    "SAGE_BRANCH" -> sageBranch
                    else -> null
                }
            },
        ),
    ).value

    private fun assertCases(cases: List<Case>) = cases.forEach { case ->
        assertEquals(case.code, code(case.tag, case.commits, case.refName), "code of $case")
        assertEquals(case.name, AppVersioning.versionName(case.tag, case.commits), "name of $case")
    }

    @Test
    fun `every published tag keeps the code it shipped with`() = assertCases(pastTags)

    @Test
    fun `the next plausible alpha, beta, rc and final tags get the codes the original script gave them`() =
        assertCases(nextTags)

    @Test
    fun `the commit count fills two digits and a hundredth commit fails the build`() {
        assertEquals(300999917, code("3.0.0", 99, null))
        assertFailsWith<IllegalArgumentException> { code("3.0.0", 100, null) }
    }

    @Test
    fun `a pre-release label outside the alpha, beta and rc bands fails the build`() {
        assertFailsWith<IllegalArgumentException> { code("3.0.0-preview1", 0, null) }
        assertFailsWith<IllegalArgumentException> { code("3.0.0-beta40", 0, null) }
        assertFailsWith<IllegalArgumentException> { code("3.0.0-rc29", 0, null) }
    }

    @Test
    fun `stages rank alpha below beta below rc below the final release`() {
        val ordered = listOf("3.0.1-alpha29", "3.0.1-beta00", "3.0.1-beta39", "3.0.1-rc00", "3.0.1-rc28", "3.0.1")
        val codes = ordered.map { code(it, 99, "release") to code(it, 0, null) }
        codes.zipWithNext().forEach { (lower, higher) -> assertTrue(lower.first < higher.second, "$ordered: $codes") }
    }

    // --- SAGE_BRANCH ------------------------------------------------------------------------------

    @Test
    fun `SAGE_BRANCH names the branch ahead of GITHUB_REF_NAME`() {
        // workflow_run: the ref is the default branch, SAGE_BRANCH the branch being released.
        assertEquals(300990019, code("3.0.0", 0, refName = "main", sageBranch = "release"))
        assertEquals(300990018, code("3.0.0", 0, refName = "main", sageBranch = "beta"))
        assertEquals(300990017, code("3.0.0", 0, refName = "release", sageBranch = "3.0.0"))
    }

    @Test
    fun `a blank SAGE_BRANCH counts as unset`() {
        assertEquals(300990019, code("3.0.0", 0, refName = "release", sageBranch = " "))
        assertEquals(300990019, code("3.0.0", 0, refName = "release", sageBranch = ""))
    }

    // --- Platforms ---------------------------------------------------------------------------------

    @Test
    fun `each platform takes its own digit and nothing else changes`() {
        fun code(platform: AppPlatform) = calculateVersionCode(
            AppVersioning.standardLayout(platform),
            VersionInputs("3.0.1-beta02", 13, env = { if (it == "GITHUB_REF_NAME") "beta" else null }),
        ).value

        assertEquals(301321318, code(AppPlatform.Android))
        assertEquals(301321328, code(AppPlatform.Desktop))
        assertEquals(301321338, code(AppPlatform.Web))
    }
}

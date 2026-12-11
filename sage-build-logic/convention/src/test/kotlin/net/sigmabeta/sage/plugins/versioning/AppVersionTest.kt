package net.sigmabeta.sage.plugins.versioning

import SageAppVersionExtension
import org.gradle.api.GradleException
import org.gradle.testfixtures.ProjectBuilder
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Each platform's version in each [VersioningMode], and the release, nightly and switch failures. */
class AppVersionTest {
    private val noBranch: (String) -> String? = { null }
    private val repos = TestRepos()

    /** A project in [dir] with `sage.app.versioning`, its `gradle.properties` holding [gradleProperties]. */
    private fun extensionIn(dir: File, gradleProperties: String = ""): SageAppVersionExtension {
        if (gradleProperties.isNotEmpty()) File(dir, "gradle.properties").writeText(gradleProperties)
        val project = ProjectBuilder.builder().withProjectDir(dir).build()
        project.pluginManager.apply("sage.app.versioning")
        return project.extensions.getByType(SageAppVersionExtension::class.java)
    }

    private fun versionOf(dir: File, platform: AppPlatform, gradleProperties: String = ""): AppVersion =
        extensionIn(dir, gradleProperties).forPlatform(platform).get()

    /** The messages of [failure] and its causes, joined, since Gradle wraps a value source's failure. */
    private fun messages(failure: Throwable): String =
        generateSequence(failure) { it.cause }.joinToString(" | ") { it.message.orEmpty() }

    private class Case(val mode: String, val gradleProperties: String, val expected: Map<AppPlatform, AppVersion>)

    @Test
    fun `every mode versions every platform`() {
        // HEAD on 1.2.3, with the branch digit of a local build (7) where the machine sets no branch variable.
        val branch = AppVersioning.standardLayout(AppPlatform.Android).branches.code(System::getenv)
        val cases = listOf(
            Case(
                "release",
                "sage.versioning.release=true\n",
                mapOf(
                    AppPlatform.Android to AppVersion("1.2.3", 123990010 + branch, "1.2.3"),
                    AppPlatform.Desktop to AppVersion("1.2.3", 123990020 + branch, "1.2.3"),
                    AppPlatform.Web to AppVersion("1.2.3", 123990030 + branch, "1.2.3"),
                ),
            ),
            Case(
                "nightly",
                "sage.versioning.nightly=261210\n",
                mapOf(
                    AppPlatform.Android to AppVersion("261210", 2612101, "26.12.10"),
                    AppPlatform.Desktop to AppVersion("261210", 2612102, "26.12.10"),
                    AppPlatform.Web to AppVersion("261210", 2612103, "26.12.10"),
                ),
            ),
            Case(
                "dev",
                "",
                mapOf(
                    AppPlatform.Android to AppVersion("0.0.0-dev", 1, "1.0.0"),
                    AppPlatform.Desktop to AppVersion("0.0.0-dev", 1, "1.0.0"),
                    AppPlatform.Web to AppVersion("0.0.0-dev", 1, "1.0.0"),
                ),
            ),
        )
        assertEquals(AppPlatform.entries.size * 3, cases.sumOf { it.expected.size }, "every mode names every platform")

        cases.forEach { case ->
            val extension = extensionIn(repos.tagged("1.2.3"), case.gradleProperties)
            AppPlatform.entries.forEach { platform ->
                assertEquals(case.expected.getValue(platform), extension.forPlatform(platform).get(), "${case.mode} $platform")
            }
            assertEquals(case.mode == "nightly", extension.nightly.get(), "${case.mode}: nightly")
        }
    }

    @Test
    fun `the switches select the mode, and a release switch other than true is off`() {
        assertEquals(VersioningMode.Dev, versioningMode(release = null, nightly = null))
        assertEquals(VersioningMode.Dev, versioningMode(release = "yes", nightly = " "))
        assertEquals(VersioningMode.Release, versioningMode(release = "true", nightly = ""))
        assertEquals(VersioningMode.Nightly(NightlyDate.parse("261210")), versioningMode(release = "false", nightly = "261210"))
    }

    @Test
    fun `both switches at once fail`() {
        val failure = assertFailsWith<GradleException> { versioningMode(release = "true", nightly = "261210") }
        assertTrue("both SAGE_RELEASE=true and a nightly date" in failure.message.orEmpty(), failure.message)

        val inProject = assertFailsWith<Exception> {
            extensionIn(repos.tempDir(), "sage.versioning.release=true\nsage.versioning.nightly=261210\n").forPlatform(AppPlatform.Web)
        }
        assertTrue("both SAGE_RELEASE=true" in messages(inProject), messages(inProject))
    }

    @Test
    fun `a nightly date must be six digits forming a calendar date`() {
        mapOf(
            "261332" to "not a calendar date",
            "261131" to "not a calendar date",
            "260229" to "not a calendar date",
            "26121" to "not six digits",
            "2612100" to "not six digits",
            "26-12-10" to "not six digits",
            "today" to "not six digits",
        ).forEach { (value, why) ->
            val failure = assertFailsWith<GradleException>(value) { NightlyDate.parse(value) }
            assertTrue(why in failure.message.orEmpty() && "'$value'" in failure.message.orEmpty(), failure.message)
        }
        assertEquals("240229", NightlyDate.parse("240229").value)
    }

    @Test
    fun `a nightly's package version drops leading zeros`() {
        assertEquals("26.1.5", NightlyDate.parse("260105").packageVersion)
        assertEquals("27.10.1", NightlyDate.parse("271001").packageVersion)
        assertEquals(AppVersion("260105", 2601052, "26.1.5"), nightlyAppVersion(NightlyDate.parse("260105"), AppPlatform.Desktop))
    }

    @Test
    fun `a release takes the bare tag as its name and the branch from SAGE_BRANCH, then GITHUB_REF_NAME`() {
        val env = mapOf("SAGE_BRANCH" to "release", "GITHUB_REF_NAME" to "main")

        assertEquals(AppVersion("3.0.0", 300990029, "3.0.0"), releaseAppVersion("3.0.0-0-gabc1234", AppPlatform.Desktop, env::get))
        assertEquals(AppVersion("0.4.0", 40990037, "1.4.0"), releaseAppVersion("0.4.0-0-gabc1234\n", AppPlatform.Web, noBranch))
    }

    @Test
    fun `a release on a tag that is not strict X Y Z fails`() {
        for (tag in listOf("3.0.1-beta02", "3.0", "v1.2.0", "1.2.3.4", "nightly")) {
            val failure = assertFailsWith<GradleException>(tag) { releaseAppVersion("$tag-0-gabc1234", AppPlatform.Desktop, noBranch) }
            assertTrue("of the form X.Y.Z" in failure.message.orEmpty() && "'$tag'" in failure.message.orEmpty(), failure.message)
        }
    }

    @Test
    fun `a release tag with a leading zero in a component fails`() {
        // 1.02.3 would pack to the same code as 1.2.3, so two tags would name one release.
        for (tag in listOf("01.2.3", "1.02.3", "1.2.03", "00.1.0")) {
            val failure = assertFailsWith<GradleException>(tag) { releaseAppVersion("$tag-0-gabc1234", AppPlatform.Web, noBranch) }
            assertTrue("of the form X.Y.Z" in failure.message.orEmpty() && "'$tag'" in failure.message.orEmpty(), failure.message)
        }
    }

    @Test
    fun `a release with commits after its tag fails`() {
        val failure = assertFailsWith<GradleException> { releaseAppVersion("1.2.0-3-gabc1234", AppPlatform.Web, noBranch) }

        assertTrue("3 commit(s) after tag '1.2.0'" in failure.message.orEmpty(), failure.message)
    }

    @Test
    fun `a release whose minor or patch is 10 or more fails`() {
        for (tag in listOf("3.10.0", "3.0.10")) {
            val failure = assertFailsWith<GradleException>(tag) { releaseAppVersion("$tag-0-gabc1234", AppPlatform.Desktop, noBranch) }
            assertTrue("release tag '$tag' doesn't fit the standard version code" in failure.message.orEmpty(), failure.message)
        }
    }

    @Test
    fun `a release with no tag fails`() {
        for (describe in listOf(null, "", "abc1234")) {
            val failure = assertFailsWith<GradleException> { releaseAppVersion(describe, AppPlatform.Desktop, noBranch) }
            assertTrue("no X.Y.Z tag is reachable from HEAD" in failure.message.orEmpty(), failure.message)
        }
    }

    // Real git, real repositories.

    @Test
    fun `describe ignores the rolling nightly tag`() {
        val dir = repos.tagged("2.1.0")
        repos.commit(dir, "nightly build")
        repos.git(dir, "tag", "nightly")

        assertTrue(gitDescribe(dir).orEmpty().startsWith("2.1.0-1-g"), gitDescribe(dir))
    }

    @Test
    fun `a release on a commit tagged both X Y Z and nightly reads X Y Z`() {
        val dir = repos.tagged("2.1.0")
        repos.git(dir, "tag", "nightly")

        assertEquals("2.1.0", versionOf(dir, AppPlatform.Desktop, RELEASE_ON).name)
    }

    @Test
    fun `a release reads the git it is built in when the value is read`() {
        val dir = repos.tagged("2.1.0")
        val desktop = extensionIn(dir, RELEASE_ON).desktop

        repos.commit(dir, "second")
        repos.git(dir, "tag", "2.2.0")

        assertEquals("2.2.0", desktop.get().name)
    }

    @Test
    fun `a release past its tag, on a pre-release tag, or without git fails when its version is read`() {
        val past = repos.tagged("2.1.0", commitsAfter = 2)
        val pastFailure = assertFailsWith<Exception> { versionOf(past, AppPlatform.Web, RELEASE_ON) }
        assertTrue("2 commit(s) after tag '2.1.0'" in messages(pastFailure), messages(pastFailure))

        val beta = repos.tagged("3.0.0-beta02")
        val betaFailure = assertFailsWith<Exception> { versionOf(beta, AppPlatform.Desktop, RELEASE_ON) }
        assertTrue("'3.0.0-beta02'" in messages(betaFailure), messages(betaFailure))

        val noGit = assertFailsWith<Exception> { versionOf(repos.tempDir(), AppPlatform.Desktop, RELEASE_ON) }
        assertTrue("no X.Y.Z tag is reachable" in messages(noGit), messages(noGit))
    }

    @Test
    fun `a shallow clone that does not reach the tag fails a release`() {
        val origin = repos.tagged("1.0.0", commitsAfter = 1)
        val clone = repos.tempDir()
        repos.git(clone, "clone", "-q", "--depth", "1", "--no-tags", "file://${origin.absolutePath}", ".")

        val failure = assertFailsWith<Exception> { versionOf(clone, AppPlatform.Desktop, RELEASE_ON) }
        assertTrue("no X.Y.Z tag is reachable" in messages(failure), messages(failure))
    }

    @Test
    fun `dev and nightly builds read no git, so they need none`() {
        assertEquals(AppVersion.DEV, versionOf(repos.tempDir(), AppPlatform.Desktop))
        assertEquals("261210", versionOf(repos.tempDir(), AppPlatform.Web, "sage.versioning.nightly=261210\n").name)
        // Past a pre-release tag, where a release would fail.
        assertEquals(AppVersion.DEV, versionOf(repos.tagged("3.0.0-beta02", commitsAfter = 2), AppPlatform.Web))
        assertFalse(extensionIn(repos.tempDir()).nightly.get())
    }

    private companion object {
        const val RELEASE_ON = "sage.versioning.release=true\n"
    }
}

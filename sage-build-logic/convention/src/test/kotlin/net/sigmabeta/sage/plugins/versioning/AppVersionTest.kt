package net.sigmabeta.sage.plugins.versioning

import SageAppVersionExtension
import org.gradle.testfixtures.ProjectBuilder
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class AppVersionTest {
    private val noBranch: (String) -> String? = { null }

    @Test
    fun `desktop and web take the Android name and code with their own platform digit`() {
        val desktop = appVersionFromDescribe("3.0.1-beta02-13-gabc1234", AppPlatform.Desktop, noBranch)
        val web = appVersionFromDescribe("3.0.1-beta02-13-gabc1234\n", AppPlatform.Web, noBranch)

        assertEquals(AppVersion("3.0.1-beta02.13", 301321327, "3.0.1", fromTag = true), desktop)
        assertEquals(AppVersion("3.0.1-beta02.13", 301321337, "3.0.1", fromTag = true), web)
    }

    @Test
    fun `the branch comes from SAGE_BRANCH, then GITHUB_REF_NAME`() {
        val env = mapOf("SAGE_BRANCH" to "release", "GITHUB_REF_NAME" to "main")

        assertEquals(300990029, appVersionFromDescribe("3.0.0-0-gabc1234", AppPlatform.Desktop, env::get).code)
    }

    @Test
    fun `the package version is numeric and its major is at least 1`() {
        fun packageVersion(describe: String) = appVersionFromDescribe(describe, AppPlatform.Desktop, noBranch).packageVersion

        assertEquals("3.0.0", packageVersion("3.0-alpha01-0-gabc1234"))
        assertEquals("2.1.1", packageVersion("2.1.1-0-gabc1234"))
        assertEquals("1.4.0", packageVersion("0.4.0-2-gabc1234"))
        assertEquals("1.0.0", packageVersion("prerelease-0-gabc1234"))
    }

    @Test
    fun `a tag whose own name ends like a describe suffix still reads whole`() {
        val version = appVersionFromDescribe("3.0.1-rc01-2-gdeadbeef", AppPlatform.Web, noBranch)

        assertEquals("3.0.1-rc01.2", version.name)
    }

    @Test
    fun `no describe output, or output that is not a describe, is the 0 0 0 fallback`() {
        assertEquals(AppVersion.FALLBACK, appVersionFromDescribe(null, AppPlatform.Desktop, noBranch))
        assertEquals(AppVersion.FALLBACK, appVersionFromDescribe("", AppPlatform.Desktop, noBranch))
        assertEquals(AppVersion.FALLBACK, appVersionFromDescribe("abc1234", AppPlatform.Desktop, noBranch))
        assertEquals("0.0.0", AppVersion.FALLBACK.name)
    }

    @Test
    fun `a tag the standard layout cannot pack fails as it does on Android`() {
        assertFailsWith<IllegalArgumentException> { appVersionFromDescribe("3.0.0-100-gabc1234", AppPlatform.Desktop, noBranch) }
        assertFailsWith<IllegalArgumentException> { appVersionFromDescribe("3.0.0-preview1-0-gabc1234", AppPlatform.Web, noBranch) }
    }

    // The value source runs the real git against a real repository.

    private fun repository(): File = Files.createTempDirectory("app-version").toFile().also { it.deleteOnExit() }

    private fun git(dir: File, vararg args: String) {
        val process = ProcessBuilder(listOf("git", "-c", "user.name=t", "-c", "user.email=t@example.com", "-c", "commit.gpgsign=false", "-c", "tag.gpgsign=false") + args)
            .directory(dir)
            .redirectErrorStream(true)
            .start()
        val output = process.inputStream.bufferedReader().readText()
        check(process.waitFor() == 0) { "git ${args.toList()} failed: $output" }
    }

    private fun commit(dir: File, message: String) = git(dir, "commit", "-q", "--allow-empty", "-m", message)

    private fun versionOf(dir: File, platform: AppPlatform): AppVersion {
        val project = ProjectBuilder.builder().withProjectDir(dir).build()
        project.pluginManager.apply("sage.app.versioning")
        return project.extensions.getByType(SageAppVersionExtension::class.java).forPlatform(platform).get()
    }

    @Test
    fun `the provider reads the latest tag and the commits since it`() {
        val dir = repository()
        git(dir, "init", "-q")
        commit(dir, "first")
        git(dir, "tag", "2.1.0")
        commit(dir, "second")
        commit(dir, "third")

        val desktop = versionOf(dir, AppPlatform.Desktop)

        assertEquals("2.1.0.2", desktop.name)
        assertEquals("2.1.0", desktop.packageVersion)
        assertTrue(desktop.fromTag)
        // The branch digit depends on the CI variables of the machine running the test.
        assertEquals(21099022, desktop.code / 10)
    }

    @Test
    fun `a repository without tags falls back to 0 0 0`() {
        val dir = repository()
        git(dir, "init", "-q")
        commit(dir, "first")

        assertEquals(AppVersion.FALLBACK, versionOf(dir, AppPlatform.Web))
    }

    @Test
    fun `a directory without git falls back to 0 0 0`() {
        assertEquals(AppVersion.FALLBACK, versionOf(repository(), AppPlatform.Desktop))
    }

    @Test
    fun `a shallow clone that does not reach the tag falls back to 0 0 0`() {
        val origin = repository()
        git(origin, "init", "-q")
        commit(origin, "first")
        git(origin, "tag", "1.0.0")
        commit(origin, "second")
        val clone = repository()
        git(clone, "clone", "-q", "--depth", "1", "--no-tags", "file://${origin.absolutePath}", ".")

        assertEquals(AppVersion.FALLBACK, versionOf(clone, AppPlatform.Desktop))
    }
}

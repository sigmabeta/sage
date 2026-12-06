import net.sigmabeta.sage.plugins.versioning.AppVersion
import net.sigmabeta.sage.plugins.web.GitReader
import net.sigmabeta.sage.plugins.web.ProcessGitReader
import net.sigmabeta.sage.plugins.web.WebBuildInfo
import net.sigmabeta.sage.plugins.web.WebBuildInfoFallbacks
import net.sigmabeta.sage.plugins.web.WebBuildInfoOverrides
import net.sigmabeta.sage.plugins.web.firstNonBlank
import net.sigmabeta.sage.plugins.web.renderWebBuildInfo
import net.sigmabeta.sage.plugins.web.resolveWebBuildInfo
import net.sigmabeta.sage.plugins.web.webBuildInfoPath
import net.sigmabeta.sage.plugins.web.webVersionWarning
import org.gradle.testfixtures.ProjectBuilder
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WebBuildInfoTest {
    private val noGit = GitReader { null }
    private val noOverrides = WebBuildInfoOverrides()

    private fun fakeGit(vararg answers: Pair<List<String>, String>): GitReader {
        val table = answers.toMap()
        return GitReader { args -> table[args.toList()] }
    }

    private val tagged = AppVersion(name = "1.2.0.3", code = 120990337, packageVersion = "1.2.0", fromTag = true)

    private val fullGit = fakeGit(
        listOf("rev-parse", "--abbrev-ref", "HEAD") to "main",
        listOf("rev-parse", "--short", "HEAD") to "abc1234",
        listOf("log", "-1", "--format=%ct") to "1700000000",
    )

    @Test
    fun `without git or overrides every value falls back`() {
        val info = resolveWebBuildInfo(noOverrides, AppVersion.FALLBACK, noGit, WebBuildInfoFallbacks())

        assertEquals(WebBuildInfo("0.0.0", 0, null, "unknown", "unknown"), info)
    }

    @Test
    fun `the fallbacks are parameters`() {
        val fallbacks = WebBuildInfoFallbacks(versionName = "0.0.0-dev", versionCode = 1, branch = "web", commit = "none")

        assertEquals(WebBuildInfo("0.0.0-dev", 1, null, "web", "none"), resolveWebBuildInfo(noOverrides, AppVersion.FALLBACK, noGit, fallbacks))
    }

    @Test
    fun `git supplies every value it can, the version from the latest tag, and the time in milliseconds`() {
        val info = resolveWebBuildInfo(noOverrides, tagged, fullGit, WebBuildInfoFallbacks())

        assertEquals(WebBuildInfo("1.2.0.3", 120990337, 1_700_000_000_000L, "main", "abc1234"), info)
    }

    @Test
    fun `overrides win over git`() {
        val overrides = WebBuildInfoOverrides(
            versionName = "9.9.9",
            versionCode = "7",
            branch = "release",
            commit = "feedbee",
            timeMs = "1234",
        )

        assertEquals(WebBuildInfo("9.9.9", 7, 1234L, "release", "feedbee"), resolveWebBuildInfo(overrides, tagged, fullGit, WebBuildInfoFallbacks()))
    }

    @Test
    fun `an override that is not a number falls through to git`() {
        val overrides = WebBuildInfoOverrides(versionCode = "seven", timeMs = "soon")

        val info = resolveWebBuildInfo(overrides, tagged, fullGit, WebBuildInfoFallbacks())

        assertEquals(120990337, info.versionCode)
        assertEquals(1_700_000_000_000L, info.buildTimeMs)
    }

    @Test
    fun `a build without git still honours overrides`() {
        val overrides = WebBuildInfoOverrides(versionName = "2.0", branch = "ci")

        assertEquals(
            WebBuildInfo("2.0", 0, null, "ci", "unknown"),
            resolveWebBuildInfo(overrides, AppVersion.FALLBACK, noGit, WebBuildInfoFallbacks()),
        )
    }

    @Test
    fun `a version that is the no-tag fallback counts as absent and the build's own fallback applies`() {
        val fallbacks = WebBuildInfoFallbacks(versionName = "0.0.0-dev", versionCode = 1)

        val info = resolveWebBuildInfo(noOverrides, AppVersion.FALLBACK.copy(name = "ignored", code = 5), fullGit, fallbacks)

        assertEquals("0.0.0-dev", info.versionName)
        assertEquals(1, info.versionCode)
    }

    @Test
    fun `a tag whose code cannot be packed keeps its name and versions the web build 0, with one warning`() {
        val unpackable = AppVersion("3.0.0.100", 0, "3.0.0", fromTag = true, codeProblem = "100 commits past tag '3.0.0': using 0.")

        val info = resolveWebBuildInfo(noOverrides, unpackable, fullGit, WebBuildInfoFallbacks())

        assertEquals("3.0.0.100", info.versionName)
        assertEquals(0, info.versionCode)
        val warning = webVersionWarning(noOverrides, unpackable, info)
        assertTrue(warning != null && "3.0.0.100" in warning && "100 commits past tag '3.0.0'" in warning, warning)
    }

    @Test
    fun `a version code override silences the unpackable-code warning`() {
        val unpackable = AppVersion("3.0.0.100", 0, "3.0.0", fromTag = true, codeProblem = "100 commits past tag '3.0.0': using 0.")
        val overrides = WebBuildInfoOverrides(versionCode = "7")

        val info = resolveWebBuildInfo(overrides, unpackable, fullGit, WebBuildInfoFallbacks())

        assertEquals(7, info.versionCode)
        assertNull(webVersionWarning(overrides, unpackable, info))
    }

    @Test
    fun `no tag warns unless a version name override is set, and a packable tag never warns`() {
        val fallback = resolveWebBuildInfo(noOverrides, AppVersion.FALLBACK, noGit, WebBuildInfoFallbacks())
        assertTrue(webVersionWarning(noOverrides, AppVersion.FALLBACK, fallback)?.startsWith("No git tag") == true)

        val named = WebBuildInfoOverrides(versionName = "2.0")
        assertNull(webVersionWarning(named, AppVersion.FALLBACK, resolveWebBuildInfo(named, AppVersion.FALLBACK, noGit, WebBuildInfoFallbacks())))
        assertNull(webVersionWarning(noOverrides, tagged, resolveWebBuildInfo(noOverrides, tagged, fullGit, WebBuildInfoFallbacks())))
    }

    @Test
    fun `the first non-blank of two providers wins, and blank values are ignored`() {
        val providers = ProjectBuilder.builder().build().providers
        val absent = providers.provider<String> { null }

        assertEquals("env", firstNonBlank(providers.provider { "env" }, providers.provider { "prop" }).get())
        assertEquals("prop", firstNonBlank(providers.provider { "  " }, providers.provider { "prop" }).get())
        assertEquals("prop", firstNonBlank(absent, providers.provider { "prop" }).get())
        assertNull(firstNonBlank(providers.provider { "" }, providers.provider { " " }).orNull)
    }

    @Test
    fun `the generated source is exactly the object the apps compile against`() {
        val source = renderWebBuildInfo(
            packageName = "com.example.web",
            generatedBy = ":apps:js:generateWebBuildInfo",
            info = WebBuildInfo("1.0", 3, 1000L, "main", "abc"),
        )

        assertEquals(
            """
            package com.example.web

            /** Generated by :apps:js:generateWebBuildInfo — do not edit. */
            internal object WebBuildInfo {
                const val VERSION_NAME: String = "1.0"
                const val VERSION_CODE: Int = 3
                val BUILD_TIME_MS: Long? = 1000L
                const val BUILD_BRANCH: String = "main"
                const val BUILD_COMMIT: String = "abc"
            }

            """.trimIndent(),
            source,
        )
    }

    @Test
    fun `an unknown build time renders as null`() {
        val source = renderWebBuildInfo("p", ":x", WebBuildInfo("1", 1, null, "b", "c"))

        assertTrue("    val BUILD_TIME_MS: Long? = null\n" in source, source)
    }

    @Test
    fun `quotes, backslashes, dollars and line breaks in values cannot break out of the string literal`() {
        val hostile = "a\"b\\c\$d\ne\rf"

        val source = renderWebBuildInfo("p", ":x", WebBuildInfo(hostile, 1, null, hostile, hostile))

        val escaped = "a\\\"b\\\\c\\\$d\\ne\\rf"
        assertTrue("const val VERSION_NAME: String = \"$escaped\"\n" in source, source)
        assertTrue("const val BUILD_BRANCH: String = \"$escaped\"\n" in source, source)
        assertTrue("const val BUILD_COMMIT: String = \"$escaped\"\n" in source, source)
        val plain = renderWebBuildInfo("p", ":x", WebBuildInfo("v", 1, null, "b", "c"))
        assertEquals(plain.lines().size, source.lines().size, "a value must not add lines to the generated source")
    }

    @Test
    fun `rendering is deterministic`() {
        val info = WebBuildInfo("1", 2, 3L, "b", "c")

        assertEquals(renderWebBuildInfo("p", ":x", info), renderWebBuildInfo("p", ":x", info))
    }

    @Test
    fun `the file lives under the package directories`() {
        assertEquals("net/sigmabeta/example/js/WebBuildInfo.kt", webBuildInfoPath("net.sigmabeta.example.js"))
    }

    // The git-backed reader runs the real git against a real repository.

    private fun tempDir(): File = Files.createTempDirectory("web-build-info").toFile().also { it.deleteOnExit() }

    private fun git(dir: File, vararg args: String) {
        val process = ProcessBuilder(listOf("git", "-c", "user.name=t", "-c", "user.email=t@example.com", "-c", "commit.gpgsign=false") + args)
            .directory(dir)
            .redirectErrorStream(true)
            .start()
        val output = process.inputStream.bufferedReader().readText()
        check(process.waitFor() == 0) { "git ${args.toList()} failed: $output" }
    }

    @Test
    fun `a checkout without dot git reads nothing`() {
        val dir = tempDir()

        val reader = ProcessGitReader(dir)

        assertNull(reader.read("rev-parse", "--short", "HEAD"))
        assertNull(reader.read("describe", "--tags", "--always", "--dirty"))
    }

    @Test
    fun `a directory that does not exist reads nothing`() {
        assertNull(ProcessGitReader(File(tempDir(), "missing")).read("rev-parse", "HEAD"))
    }

    @Test
    fun `a machine without git reads nothing`() {
        assertNull(ProcessGitReader(tempDir(), executable = "sage-no-such-git-executable").read("rev-parse", "HEAD"))
    }

    @Test
    fun `a clean checkout and a dirty one differ only by the dirty marker`() {
        val dir = tempDir()
        git(dir, "init", "-q")
        File(dir, "a.txt").writeText("one")
        git(dir, "add", "a.txt")
        git(dir, "commit", "-q", "-m", "first")
        val reader = ProcessGitReader(dir)

        val clean = reader.read("describe", "--tags", "--always", "--dirty")
        File(dir, "a.txt").writeText("two")
        val dirty = reader.read("describe", "--tags", "--always", "--dirty")

        assertFalse(clean!!.endsWith("-dirty"), clean)
        assertEquals("$clean-dirty", dirty)
        assertEquals("1", reader.read("rev-list", "--count", "HEAD"))
        assertEquals(clean, reader.read("rev-parse", "--short", "HEAD"))
    }

    @Test
    fun `a repository with a tag describes by the tag`() {
        val dir = tempDir()
        git(dir, "init", "-q")
        File(dir, "a.txt").writeText("one")
        git(dir, "add", "a.txt")
        git(dir, "commit", "-q", "-m", "first")
        git(dir, "tag", "v3.1")

        assertEquals("v3.1", ProcessGitReader(dir).read("describe", "--tags", "--always", "--dirty"))
    }
}

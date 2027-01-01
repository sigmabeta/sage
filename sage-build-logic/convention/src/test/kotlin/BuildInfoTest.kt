import net.sigmabeta.sage.plugins.buildinfo.BuildIdentity
import net.sigmabeta.sage.plugins.buildinfo.BuildInfo
import net.sigmabeta.sage.plugins.buildinfo.BuildInfoFallbacks
import net.sigmabeta.sage.plugins.buildinfo.BuildInfoOverrides
import net.sigmabeta.sage.plugins.buildinfo.GitReader
import net.sigmabeta.sage.plugins.buildinfo.ProcessGitReader
import net.sigmabeta.sage.plugins.buildinfo.firstNonBlank
import net.sigmabeta.sage.plugins.buildinfo.renderBuildInfoFile
import net.sigmabeta.sage.plugins.buildinfo.resolveBuildIdentity
import net.sigmabeta.sage.plugins.buildinfo.resolveBuildInfo
import net.sigmabeta.sage.plugins.buildinfo.versionOverridden
import net.sigmabeta.sage.plugins.desktop.desktopBuildInfoPath
import net.sigmabeta.sage.plugins.desktop.renderDesktopBuildInfo
import net.sigmabeta.sage.plugins.versioning.AppVersion
import net.sigmabeta.sage.plugins.web.renderWebBuildInfo
import net.sigmabeta.sage.plugins.web.renderWebBuildInfoScript
import net.sigmabeta.sage.plugins.web.webIndexHtmlProblem
import net.sigmabeta.sage.plugins.web.webBuildInfoPath
import org.gradle.testfixtures.ProjectBuilder
import java.io.File
import java.nio.file.Files
import java.util.Properties
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The build info core shared by `WebBuildInfo`, `DesktopBuildInfo` and the packaged file, and the rendering of each. */
class BuildInfoTest {
    private val noGit = GitReader { null }
    private val noOverrides = BuildInfoOverrides()

    private fun fakeGit(vararg answers: Pair<List<String>, String>): GitReader {
        val table = answers.toMap()
        return GitReader { args -> table[args.toList()] }
    }

    private val tagged = AppVersion(name = "1.2.0", code = 120990037, packageVersion = "1.2.0")

    private val fullGit = fakeGit(
        listOf("rev-parse", "--abbrev-ref", "HEAD") to "main",
        listOf("rev-parse", "--short", "HEAD") to "abc1234",
        listOf("rev-parse", "--verify", "HEAD") to FULL_COMMIT,
        listOf("log", "-1", "--format=%ct") to "1700000000",
    )

    @Test
    fun `a dev build without git or overrides takes every fallback, by default the dev version`() {
        val info = resolveBuildInfo(noOverrides, AppVersion.DEV, noGit, BuildInfoFallbacks())

        assertEquals(BuildInfo("0.0.0-dev", 1, null, "unknown", "unknown"), info)
    }

    @Test
    fun `the fallbacks are parameters`() {
        val fallbacks = BuildInfoFallbacks(versionName = "desktop", versionCode = 5, branch = "web", commit = "none")

        assertEquals(BuildInfo("desktop", 5, null, "web", "none"), resolveBuildInfo(noOverrides, AppVersion.DEV, noGit, fallbacks))
    }

    @Test
    fun `git supplies every value it can, the version from the build's mode, and the time in milliseconds`() {
        val info = resolveBuildInfo(noOverrides, tagged, fullGit, BuildInfoFallbacks())

        assertEquals(BuildInfo("1.2.0", 120990037, 1_700_000_000_000L, "main", "abc1234"), info)
        val nightly = AppVersion("261210", 2612103, "26.12.10")
        assertEquals("261210" to 2612103, resolveBuildInfo(noOverrides, nightly, fullGit, BuildInfoFallbacks()).let { it.versionName to it.versionCode })
    }

    @Test
    fun `overrides win over git`() {
        val overrides = BuildInfoOverrides(
            versionName = "9.9.9",
            versionCode = "7",
            branch = "release",
            commit = "feedbee",
            timeMs = "1234",
        )

        assertEquals(BuildInfo("9.9.9", 7, 1234L, "release", "feedbee"), resolveBuildInfo(overrides, tagged, fullGit, BuildInfoFallbacks()))
    }

    @Test
    fun `an override that is not a number falls through to git`() {
        val overrides = BuildInfoOverrides(versionCode = "seven", timeMs = "soon")

        val info = resolveBuildInfo(overrides, tagged, fullGit, BuildInfoFallbacks())

        assertEquals(120990037, info.versionCode)
        assertEquals(1_700_000_000_000L, info.buildTimeMs)
    }

    @Test
    fun `a build without git still honours overrides`() {
        val overrides = BuildInfoOverrides(versionName = "2.0", branch = "ci")

        assertEquals(
            BuildInfo("2.0", 1, null, "ci", "unknown"),
            resolveBuildInfo(overrides, AppVersion.DEV, noGit, BuildInfoFallbacks()),
        )
    }

    @Test
    fun `the dev version counts as absent and the build's own fallback applies`() {
        val fallbacks = BuildInfoFallbacks(versionName = "desktop", versionCode = 1)

        val info = resolveBuildInfo(noOverrides, AppVersion.DEV, fullGit, fallbacks)

        assertEquals("desktop", info.versionName)
        assertEquals(1, info.versionCode)
    }

    @Test
    fun `a build whose name and code are both overridden needs no version of its own`() {
        val both = BuildInfoOverrides(versionName = "3.1.0", versionCode = "310990037")

        assertTrue(both.versionOverridden())
        assertFalse(BuildInfoOverrides(versionName = "3.1.0").versionOverridden())
        assertFalse(BuildInfoOverrides(versionName = "3.1.0", versionCode = "soon").versionOverridden())
        assertEquals(BuildInfo("3.1.0", 310990037, null, "unknown", "unknown"), resolveBuildInfo(both, null, noGit, BuildInfoFallbacks()))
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
    fun `the packaged identity comes from its overrides, else git, else the fallbacks`() {
        fun identity(branch: String?, commit: String?, timeMs: String?, git: GitReader) =
            resolveBuildIdentity(branch, commit, timeMs, git, "none")

        assertEquals(BuildIdentity("main", FULL_COMMIT, 1_700_000_000_000L), identity(null, null, null, fullGit))
        assertEquals(BuildIdentity("ci", "feedbee", 5L), identity("ci", "feedbee", "5", fullGit))
        assertEquals(BuildIdentity("main", FULL_COMMIT, 1_700_000_000_000L), identity(" ", " ", "soon", fullGit))
        assertEquals(BuildIdentity("none", "unknown", null), identity(null, null, null, noGit))
    }

    @Test
    fun `the full commit is read past a warning that git prints with it`() {
        val warning = "warning: unable to access '/root/.config/git/config': Permission denied"
        fun commit(output: String) =
            resolveBuildIdentity(null, null, null, fakeGit(listOf("rev-parse", "--verify", "HEAD") to output), "none").commit

        assertEquals(FULL_COMMIT, commit("$warning\n$FULL_COMMIT"))
        assertEquals("unknown", commit(warning))
    }

    @Test
    fun `on a detached head every platform's branch is the short commit`() {
        val detached = fakeGit(
            listOf("rev-parse", "--abbrev-ref", "HEAD") to "HEAD",
            listOf("rev-parse", "--short", "HEAD") to "abc1234",
        )
        // The packaged file, and the web and desktop objects.
        val resolvers = listOf<(String?, GitReader) -> String>(
            { branch, git -> resolveBuildIdentity(branch, null, null, git, "none").branch },
            { branch, git ->
                val overrides = BuildInfoOverrides(branch = branch)
                resolveBuildInfo(overrides, AppVersion.DEV, git, BuildInfoFallbacks(branch = "none")).branch
            },
        )

        resolvers.forEach { branch ->
            assertEquals("abc1234", branch(null, detached))
            assertEquals("ci", branch("ci", detached))
            assertEquals("main", branch(null, fullGit))
            assertEquals("none", branch(null, fakeGit(listOf("rev-parse", "--abbrev-ref", "HEAD") to "HEAD")))
        }
    }

    @Test
    fun `the packaged file holds the branch, the commit and its time, which is left out when unknown`() {
        assertEquals(
            "branch=feature/x=1\ncommit=$FULL_COMMIT\ncommitTimeMs=1700000000000\n",
            renderBuildInfoFile(BuildIdentity("feature/x=1", FULL_COMMIT, 1_700_000_000_000L)),
        )
        assertEquals("branch=unknown\ncommit=unknown\n", renderBuildInfoFile(BuildIdentity("unknown", "unknown", null)))
    }

    @Test
    fun `any branch name survives the packaged file's properties format`() {
        listOf("feature/x=1", "a:b#c!d", "back\\slash", "f\u00fcr/\u65e5\u672c", "line\nbreak\r\ttab").forEach { branch ->
            val text = renderBuildInfoFile(BuildIdentity(branch, "c", 1L))

            assertEquals(branch, Properties().apply { load(text.reader()) }.getProperty("branch"))
            assertTrue(text.all { it == '\n' || it in ' '..'~' }, text)
        }
    }

    @Test
    fun `the generated web source holds no identity and reads it from the global at runtime`() {
        val source = renderWebBuildInfo(packageName = "com.example.web", generatedBy = ":apps:js:generateWebBuildInfo")

        assertTrue(source.startsWith("package com.example.web\n"), source)
        assertTrue("internal object WebBuildInfo {\n" in source, source)
        assertTrue("    val VERSION_NAME: String get() = string(\"versionName\")\n" in source, source)
        assertTrue("    val VERSION_CODE: Int get() = number(\"versionCode\").toInt()\n" in source, source)
        assertTrue("    val BUILD_TIME_MS: Long? get() =" in source, source)
        assertTrue("    val BUILD_BRANCH: String get() = string(\"branch\")\n" in source, source)
        assertTrue("    val BUILD_COMMIT: String get() = string(\"commit\")\n" in source, source)
        assertTrue("js(\"globalThis.sageBuildInfo\")" in source, source)
        assertFalse("const val" in source, source)
    }

    @Test
    fun `a page without build-info js fails with a message that names it`() {
        val source = renderWebBuildInfo("p", ":apps:js:generateWebBuildInfo")

        assertTrue(
            "error(\"globalThis.sageBuildInfo is not set: the page must load build-info.js " +
                "(written by :apps:js:generateWebBuildInfo) with a <script> before the app bundle.\")" in source,
            source,
        )
    }

    @Test
    fun `the script sets the global to the identity`() {
        val script = renderWebBuildInfoScript(":apps:js:generateWebBuildInfo", BuildInfo("1.0", 3, 1000L, "main", "abc"))

        assertEquals(
            """
            // Generated by :apps:js:generateWebBuildInfo — do not edit. WebBuildInfo reads it.
            globalThis.sageBuildInfo = Object.freeze({"versionName": "1.0", "versionCode": 3, "buildTimeMs": 1000, "branch": "main", "commit": "abc"});

            """.trimIndent(),
            script,
        )
    }

    @Test
    fun `the desktop object has the web object's fields as plain vals`() {
        val source = renderDesktopBuildInfo(
            packageName = "com.example.desktop",
            generatedBy = ":apps:jvm:generateDesktopBuildInfo",
            info = BuildInfo("1.2.0.3", 120990327, 1_700_000_000_000L, "main", "abc1234"),
        )

        assertEquals(
            """
            package com.example.desktop

            /** Generated by :apps:jvm:generateDesktopBuildInfo — do not edit. */
            internal object DesktopBuildInfo {
                val VERSION_NAME: String = "1.2.0.3"
                val VERSION_CODE: Int = 120990327
                val BUILD_TIME_MS: Long? = 1700000000000L
                val BUILD_BRANCH: String = "main"
                val BUILD_COMMIT: String = "abc1234"
            }

            """.trimIndent(),
            source,
        )
    }

    @Test
    fun `the desktop object escapes values like the web one`() {
        val hostile = "a\"b\\c\$d\ne\rf"

        val source = renderDesktopBuildInfo("p", ":x", BuildInfo(hostile, 1, null, hostile, hostile))

        assertTrue("    val BUILD_COMMIT: String = \"a\\\"b\\\\c\\\$d\\ne\\rf\"\n" in source, source)
        assertEquals("net/sigmabeta/example/jvm/DesktopBuildInfo.kt", desktopBuildInfoPath("net.sigmabeta.example.jvm"))
    }

    @Test
    fun `an unknown build time renders as null`() {
        val script = renderWebBuildInfoScript(":x", BuildInfo("1", 1, null, "b", "c"))

        assertTrue("\"buildTimeMs\": null," in script, script)
    }

    @Test
    fun `quotes, backslashes and line breaks in values cannot break out of the script's string literals`() {
        val hostile = "a\"b\\c\$d\ne\rf\u2028g</script>"

        val script = renderWebBuildInfoScript(":x", BuildInfo(hostile, 1, null, hostile, hostile))

        val escaped = "\"a\\\"b\\\\c\$d\\u000ae\\u000df\\u2028g</script>\""
        assertTrue("\"versionName\": $escaped," in script, script)
        assertTrue("\"branch\": $escaped," in script, script)
        assertTrue("\"commit\": $escaped}" in script, script)
        assertEquals(2, script.lines().size - 1, "a value must not add lines to the script")
    }

    @Test
    fun `rendering is deterministic`() {
        val info = BuildInfo("1", 2, 3L, "b", "c")

        assertEquals(renderWebBuildInfo("p", ":x"), renderWebBuildInfo("p", ":x"))
        assertEquals(renderWebBuildInfoScript(":x", info), renderWebBuildInfoScript(":x", info))
    }

    @Test
    fun `the file lives under the package directories`() {
        assertEquals("net/sigmabeta/example/js/WebBuildInfo.kt", webBuildInfoPath("net.sigmabeta.example.js"))
    }

    // index.html must load build-info.js, synchronously, before the bundle.

    @Test
    fun `a page that loads build-info js before the bundle passes`() {
        val html = "<head><script src=\"build-info.js\"></script></head><body><script src=\"app.js\"></script></body>"

        assertNull(webIndexHtmlProblem(html, "app.js"))
        assertNull(webIndexHtmlProblem("<script src='./build-info.js?v=1'></script><script src=app.js></script>", "app.js"))
    }

    @Test
    fun `a page that does not load build-info js fails with the line to add`() {
        val problem = webIndexHtmlProblem("<!-- <script src=\"build-info.js\"></script> --><script src=\"app.js\"></script>", "app.js")

        assertEquals(
            "It does not load build-info.js, which WebBuildInfo reads the build identity from. " +
                "Add <script src=\"build-info.js\"></script> before <script src=\"app.js\"></script>.",
            problem,
        )
    }

    @Test
    fun `a page that loads build-info js after the bundle fails`() {
        val late = webIndexHtmlProblem("<script src=\"app.js\"></script><script src=\"build-info.js\"></script>", "app.js")

        assertTrue(late!!.startsWith("It loads build-info.js after the app bundle."), late)
    }

    @Test
    fun `only a plain synchronous classic script tag passes`() {
        // The build-info.js tag's attributes, before src, and the attribute the problem names (null: it passes).
        val cases = listOf(
            "" to null,
            "type=\"text/javascript\"" to null,
            "type=\"application/javascript\"" to null,
            "TYPE=\"Text/JavaScript\"" to null,
            "type=\"\"" to null,
            "data-async-loaded" to null,
            "data-defer=\"1\" class=\"nomodule-ish\"" to null,
            "async" to "`async`",
            "ASYNC=\"async\"" to "`async`",
            "defer" to "`defer`",
            "nomodule" to "`nomodule`",
            "type=\"module\"" to "`type=\"module\"`",
            "type=module" to "`type=\"module\"`",
            "type=\"text/plain\"" to "`type=\"text/plain\"`",
            "type='importmap'" to "`type=\"importmap\"`",
        )
        cases.forEach { (attributes, named) ->
            val problem = webIndexHtmlProblem("<script $attributes src=\"build-info.js\"></script><script src=\"app.js\"></script>", "app.js")
            if (named == null) {
                assertNull(problem, attributes)
            } else {
                assertTrue(problem != null && problem.startsWith("It loads build-info.js with $named;"), "$attributes: $problem")
            }
        }
    }

    @Test
    fun `the src must name build-info js at the page's root`() {
        fun problem(src: String) = webIndexHtmlProblem("<script src=\"$src\"></script><script src=\"app.js\"></script>", "app.js")

        listOf("build-info.js", "./build-info.js", "/build-info.js", "build-info.js?v=2#x", " build-info.js ", "build-info.js?defer=async#type=module").forEach { src ->
            assertNull(problem(src), src)
        }
        listOf("js/build-info.js", "defer/build-info.js", "./js/build-info.js", "build-info.json", "my-build-info.js").forEach { src ->
            assertTrue(problem(src)!!.startsWith("It does not load build-info.js"), src)
        }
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

    private companion object {
        const val FULL_COMMIT = "0123456789abcdef0123456789abcdef01234567"
    }
}

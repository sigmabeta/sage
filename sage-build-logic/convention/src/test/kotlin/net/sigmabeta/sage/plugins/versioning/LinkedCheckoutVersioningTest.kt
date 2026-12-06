package net.sigmabeta.sage.plugins.versioning

import io.github.reactivecircus.appversioning.GitTag
import io.github.reactivecircus.appversioning.VariantInfo
import org.gradle.api.provider.Provider
import org.gradle.api.provider.ProviderFactory
import org.gradle.testfixtures.ProjectBuilder
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * In a linked worktree SAGE versions an Android build itself, because the app-versioning plugin can't. For the
 * same commit it must give what the plugin gives in the main checkout. The plugin side here is the plugin's own
 * code: its `GitClient.describeLatestTag` and `toGitTag`, run in the main checkout, fed to the same customizer.
 */
class LinkedCheckoutVersioningTest {
    private val release = VariantInfo("release", "", "release")

    private fun tempDir(): File = Files.createTempDirectory("linked-checkout").toFile().canonicalFile.also { it.deleteOnExit() }

    private fun git(dir: File, vararg args: String): String {
        val process = ProcessBuilder(
            listOf("git", "-c", "user.name=t", "-c", "user.email=t@example.com", "-c", "commit.gpgsign=false", "-c", "tag.gpgsign=false") + args,
        ).directory(dir).redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().readText()
        check(process.waitFor() == 0) { "git ${args.toList()} failed: $output" }
        return output.trim()
    }

    private fun commit(dir: File, message: String) = git(dir, "commit", "-q", "--allow-empty", "-m", message)

    /** A main checkout and a linked worktree of it at the same commit. */
    private class Checkouts(val main: File, val linked: File)

    private fun checkouts(build: (File) -> Unit): Checkouts {
        val main = tempDir()
        git(main, "init", "-q")
        build(main)
        val linked = File(tempDir(), "linked")
        git(main, "worktree", "add", "-q", "--detach", linked.absolutePath)
        return Checkouts(main, linked)
    }

    /** What the plugin reads in [dir]: its GitClient (internal to the plugin, hence reflection) and its parser. */
    private fun pluginGitTag(dir: File, tagFilter: String? = null): GitTag? {
        val clientClass = Class.forName("io.github.reactivecircus.appversioning.internal.GitClient")
        val companion = clientClass.getField("Companion").get(null)
        val client = companion.javaClass.getMethod("open", File::class.java).invoke(companion, dir)
        val describe = clientClass.getMethod("describeLatestTag", String::class.java).invoke(client, tagFilter) as String?
            ?: return null
        val parse = Class.forName("io.github.reactivecircus.appversioning.GitTagKt").getMethod("toGitTag", String::class.java)
        return parse.invoke(null, describe) as GitTag?
    }

    private fun providersAt(dir: File): ProviderFactory = ProjectBuilder.builder().withProjectDir(dir).build().providers

    private fun describeAt(dir: File, tagFilter: String? = null): Provider<String> =
        providersAt(dir).of(GitDescribeSource::class.java) {
            parameters.repositoryRoot.set(dir)
            if (tagFilter != null) parameters.tagFilter.set(tagFilter)
        }

    /** The standard customizers, with the branch variables given rather than read from this machine. */
    private fun code(env: Map<String, String>): VersionCustomizer<Int> = { tag, providers, _ ->
        AppVersioning.versionCode(AppVersioning.standardLayout(AppPlatform.Android), tag.rawTagName, tag.commitsSinceLatestTag, providers, env::get)
    }

    private val name: VersionCustomizer<String> = StandardVersionName()

    /** The worktree path, end to end: the value source in the linked checkout, then [releaseVersionFromDescribe]. */
    private fun linkedVersion(dir: File, code: VersionCustomizer<Int>, tagFilter: String? = null): VariantVersion =
        releaseVersionFromDescribe(describeAt(dir, tagFilter), providersAt(dir), code, name, release, release = true)

    /** The plugin path: the plugin's tag in the main checkout, through the same customizers. */
    private fun pluginVersion(dir: File, code: VersionCustomizer<Int>, tagFilter: String? = null): Pair<Int, String> {
        val tag = assertNotNull(pluginGitTag(dir, tagFilter))
        val providers = providersAt(dir)
        return code(tag, providers, release) to name(tag, providers, release)
    }

    private fun assertParity(checkouts: Checkouts, env: Map<String, String>, expectedCode: Int, expectedName: String) {
        assertTrue(isLinkedCheckout(checkouts.linked), "a linked worktree's .git is a file")
        assertFalse(isLinkedCheckout(checkouts.main))

        val plugin = pluginVersion(checkouts.main, code(env))
        val linked = linkedVersion(checkouts.linked, code(env))

        assertEquals(expectedCode to expectedName, plugin, "plugin path")
        assertEquals(plugin, linked.code.get() to linked.name.get(), "linked worktree path")
        // The same GitTag on both sides, hash included.
        assertEquals(pluginGitTag(checkouts.main), gitTagFromDescribe(describeAt(checkouts.linked).get()))
    }

    @Test
    fun `a final tag with commits after it gives the same code and name in a linked worktree`() {
        val checkouts = checkouts { dir ->
            commit(dir, "one")
            git(dir, "tag", "2.1.0")
            repeat(3) { commit(dir, "after $it") }
        }

        assertParity(checkouts, emptyMap(), 210990317, "2.1.0.3")
    }

    @Test
    fun `a pre-release tag gives the same code and name in a linked worktree`() {
        val checkouts = checkouts { dir ->
            commit(dir, "one")
            git(dir, "tag", "2.1.0")
            commit(dir, "two")
            git(dir, "tag", "-a", "3.0.0-beta02", "-m", "beta")
            repeat(2) { commit(dir, "after $it") }
        }

        assertParity(checkouts, emptyMap(), 300320217, "3.0.0-beta02.2")
    }

    @Test
    fun `SAGE_BRANCH release gives the same code in a linked worktree`() {
        val checkouts = checkouts { dir ->
            commit(dir, "one")
            git(dir, "tag", "2.1.0")
            repeat(3) { commit(dir, "after $it") }
        }

        assertParity(checkouts, mapOf("SAGE_BRANCH" to "release", "GITHUB_REF_NAME" to "main"), 210990319, "2.1.0.3")
    }

    @Test
    fun `the standard customizers themselves agree on both paths`() {
        val checkouts = checkouts { dir ->
            commit(dir, "one")
            git(dir, "tag", "1.2.3")
            commit(dir, "two")
        }
        val standard = StandardVersionCode(AppPlatform.Android)

        val linked = linkedVersion(checkouts.linked, standard)

        assertEquals(pluginVersion(checkouts.main, standard), linked.code.get() to linked.name.get())
    }

    @Test
    fun `a tag filter picks the same tag on both paths`() {
        val checkouts = checkouts { dir ->
            commit(dir, "one")
            git(dir, "tag", "app-1.0.0")
            commit(dir, "two")
            git(dir, "tag", "other-9.0.0")
            commit(dir, "three")
        }

        assertEquals("app-1.0.0", pluginGitTag(checkouts.main, "app-*")?.rawTagName)
        assertEquals(pluginGitTag(checkouts.main, "app-*"), gitTagFromDescribe(describeAt(checkouts.linked, "app-*").get()))
    }

    @Test
    fun `without a reachable tag the release fails when the version is read, not when it is wired`() {
        val checkouts = checkouts { dir -> commit(dir, "untagged") }

        assertNull(pluginGitTag(checkouts.main))
        val linked = linkedVersion(checkouts.linked, code(emptyMap()))

        val message = assertFailsWith<IllegalStateException> { linked.code.get() }.message.orEmpty()
        assertTrue("no git tag is reachable from HEAD" in message, message)
        assertEquals("", linked.name.get())
    }

    @Test
    fun `a code the layout cannot pack fails the Android release in a linked worktree too`() {
        val checkouts = checkouts { dir ->
            commit(dir, "one")
            git(dir, "tag", "2.1.0")
            repeat(100) { commit(dir, "after $it") }
        }

        assertFailsWith<IllegalArgumentException> { linkedVersion(checkouts.linked, code(emptyMap())).code.get() }
    }

    @Test
    fun `a missing customizer fails with a message that says why`() {
        val checkouts = checkouts { dir ->
            commit(dir, "one")
            git(dir, "tag", "2.1.0")
        }

        val version = releaseVersionFromDescribe(describeAt(checkouts.linked), providersAt(checkouts.linked), null, null, release, release = true)

        val message = assertFailsWith<IllegalArgumentException> { version.code.get() }.message.orEmpty()
        assertTrue("linked worktree" in message && "overrideVersionCode" in message, message)
    }

    @Test
    fun `a directory without git counts as a checkout the plugin cannot version`() {
        assertTrue(isLinkedCheckout(tempDir()))
    }

    @Test
    fun `describe output reads as the plugin reads it`() {
        assertEquals(GitTag("3.0.0-rc01", 2, "deadbeef"), gitTagFromDescribe("3.0.0-rc01-2-gdeadbeef\n"))
        assertNull(gitTagFromDescribe("deadbeef"))
        assertNull(gitTagFromDescribe(""))
        assertNull(gitTagFromDescribe(null))
    }
}

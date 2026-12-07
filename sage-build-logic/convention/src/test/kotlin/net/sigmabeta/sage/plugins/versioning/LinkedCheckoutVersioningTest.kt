package net.sigmabeta.sage.plugins.versioning

import io.github.reactivecircus.appversioning.GitTag
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Which git files the plugin's task should watch, per kind of checkout. Real repositories, real worktrees. */
class LinkedCheckoutVersioningTest {
    private val repos = TestRepos()

    @Test
    fun `a clone's own git directory is left to the plugin`() {
        val main = repos.tagged("1.0.0")

        assertEquals(GitCheckout.Repository, gitCheckout(main))
    }

    @Test
    fun `a branch worktree watches the common refs and its own HEAD`() {
        val main = repos.tagged("1.0.0")
        val linked = repos.worktree(main, branch = "feature")

        val checkout = assertIs<GitCheckout.Linked>(gitCheckout(linked))

        assertEquals(File(main, ".git/refs").canonicalFile, checkout.refs)
        assertEquals(repos.gitDir(linked).resolve("HEAD"), checkout.head)
        assertEquals("ref: refs/heads/feature", checkout.head.readText().trim())
    }

    @Test
    fun `a detached worktree watches the common refs and its own HEAD`() {
        val main = repos.tagged("1.0.0")
        val linked = repos.worktree(main)

        val checkout = assertIs<GitCheckout.Linked>(gitCheckout(linked))

        assertEquals(File(main, ".git/refs").canonicalFile, checkout.refs)
        assertEquals(repos.git(linked, "rev-parse", "HEAD"), checkout.head.readText().trim())
    }

    @Test
    fun `a checkout whose git directory has no commondir, like a submodule, watches that directory`() {
        val main = repos.tagged("1.0.0")
        val moved = File(repos.tempDir(), "modules/app").apply { parentFile.mkdirs() }
        File(main, ".git").renameTo(moved)
        File(main, ".git").writeText("gitdir: ${moved.relativeTo(main.canonicalFile).path}\n")

        val checkout = assertIs<GitCheckout.Linked>(gitCheckout(main))

        assertEquals(moved.canonicalFile.resolve("refs"), checkout.refs)
        assertEquals(moved.canonicalFile.resolve("HEAD"), checkout.head)
    }

    @Test
    fun `no git, or a git file that leads nowhere, is no checkout, with the reason`() {
        val bare = repos.tempDir()
        assertTrue("has no .git" in assertIs<GitCheckout.None>(gitCheckout(bare)).reason)

        File(bare, ".git").writeText("not a pointer\n")
        assertTrue("gitdir:" in assertIs<GitCheckout.None>(gitCheckout(bare)).reason)

        File(bare, ".git").writeText("gitdir: ../nowhere\n")
        assertTrue("no HEAD" in assertIs<GitCheckout.None>(gitCheckout(bare)).reason)
    }

    @Test
    fun `the plugin's own git client reads the same tag in a worktree as in the main checkout`() {
        val main = repos.tagged("3.0.0-beta02", commitsAfter = 2)
        val linked = repos.worktree(main)

        val tag = assertNotNull(pluginGitTag(linked))
        assertEquals("3.0.0-beta02" to 2, tag.rawTagName to tag.commitsSinceLatestTag)
        assertEquals(pluginGitTag(main), tag)
    }

    /** What the plugin reads in [dir]: its GitClient (internal to the plugin, hence reflection) and its parser. */
    private fun pluginGitTag(dir: File): GitTag? {
        val clientClass = Class.forName("io.github.reactivecircus.appversioning.internal.GitClient")
        val companion = clientClass.getField("Companion").get(null)
        val client = companion.javaClass.getMethod("open", File::class.java).invoke(companion, dir)
        val describe = clientClass.getMethod("describeLatestTag", String::class.java).invoke(client, null) as String?
        val parse = Class.forName("io.github.reactivecircus.appversioning.GitTagKt").getMethod("toGitTag", String::class.java)
        return assertNotNull(describe).let { parse.invoke(null, it) as GitTag? }
    }
}

/** Throwaway git repositories and worktrees. */
class TestRepos {
    fun tempDir(): File = kotlin.io.path.createTempDirectory("sage-git").toFile().canonicalFile.also { it.deleteOnExit() }

    fun git(dir: File, vararg args: String): String {
        val process = ProcessBuilder(
            listOf("git", "-c", "user.name=t", "-c", "user.email=t@example.com", "-c", "commit.gpgsign=false", "-c", "tag.gpgsign=false") + args,
        ).directory(dir).redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().readText()
        check(process.waitFor() == 0) { "git ${args.toList()} failed: $output" }
        return output.trim()
    }

    fun commit(dir: File, message: String) = git(dir, "commit", "-q", "--allow-empty", "-m", message)

    /** A repository with [tag] on its first commit and [commitsAfter] commits after it. */
    fun tagged(tag: String, commitsAfter: Int = 0, dir: File = tempDir()): File {
        git(dir, "init", "-q")
        commit(dir, "tagged")
        git(dir, "tag", tag)
        repeat(commitsAfter) { commit(dir, "after $it") }
        return dir
    }

    /** A linked worktree of [main] at its HEAD, on a new [branch] or detached. */
    fun worktree(main: File, branch: String? = null): File {
        val linked = File(tempDir(), "linked")
        if (branch != null) {
            git(main, "worktree", "add", "-q", "-b", branch, linked.path)
        } else {
            git(main, "worktree", "add", "-q", "--detach", linked.path)
        }
        return linked
    }

    /** The git directory a linked checkout's `.git` file names. */
    fun gitDir(linked: File): File =
        File(File(linked, ".git").readText().removePrefix("gitdir:").trim()).canonicalFile
}

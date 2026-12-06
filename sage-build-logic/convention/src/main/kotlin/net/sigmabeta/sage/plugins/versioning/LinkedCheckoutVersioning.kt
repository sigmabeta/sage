package net.sigmabeta.sage.plugins.versioning

import io.github.reactivecircus.appversioning.AppVersioningExtension
import io.github.reactivecircus.appversioning.tasks.GenerateAppVersionInfo
import org.gradle.api.GradleException
import java.io.File

/**
 * What kind of git checkout the root project is, as far as the app-versioning plugin's task cares. The plugin runs
 * git in the root project directory, which works in any checkout, but it also takes `<root>/.git/refs` and
 * `<root>/.git/HEAD` as task inputs and fails ("is not a git root directory") when they don't exist.
 */
sealed interface GitCheckout {
    /** `.git` is a directory: the plugin's own defaults are right. */
    data object Repository : GitCheckout

    /**
     * `.git` is a file pointing at the checkout's git directory: a linked worktree (`git worktree add`), or a
     * submodule. [refs] holds branches and tags, in the common directory a linked worktree shares with the main
     * checkout; [head] is the checkout's own `HEAD`. A branch commit moves [refs], a detached commit moves [head], and
     * a new tag adds to [refs], so the plugin's task reruns exactly when it would in a normal clone.
     */
    data class Linked(val refs: File, val head: File) : GitCheckout

    /** No `.git` (a source archive), or one git can't be pointed through. */
    data class None(val reason: String) : GitCheckout
}

/** The [GitCheckout] of [rootDirectory]. Reads files only: safe at configuration time. */
fun gitCheckout(rootDirectory: File): GitCheckout {
    val dotGit = File(rootDirectory, ".git")
    if (dotGit.isDirectory) return GitCheckout.Repository
    if (!dotGit.isFile) return GitCheckout.None("$rootDirectory has no .git")

    val pointer = dotGit.readText().lineSequence().firstOrNull { it.startsWith(GITDIR_PREFIX) }
        ?.removePrefix(GITDIR_PREFIX)?.trim()
        ?: return GitCheckout.None("$dotGit does not name a git directory (no '$GITDIR_PREFIX' line)")
    val gitDir = File(pointer).let { if (it.isAbsolute) it else File(rootDirectory, pointer) }.canonicalFile
    val head = File(gitDir, "HEAD")
    if (!head.isFile) return GitCheckout.None("$dotGit points at $gitDir, which has no HEAD")

    // A linked worktree's git directory names the common one (relative to itself); a submodule's is its own.
    val commonFile = File(gitDir, "commondir")
    val commonDir = if (commonFile.isFile) {
        File(commonFile.readText().trim()).let { if (it.isAbsolute) it else File(gitDir, it.path) }.canonicalFile
    } else {
        gitDir
    }
    val refs = File(commonDir, "refs")
    if (!refs.isDirectory) return GitCheckout.None("$dotGit points at $gitDir, whose common directory $commonDir has no refs")
    return GitCheckout.Linked(refs = refs, head = head)
}

private const val GITDIR_PREFIX = "gitdir:"

/**
 * Points the plugin's [task] at [checkout]'s git files where the plugin's defaults miss them. An app that set
 * `gitRootDirectory` or `bareGitRepoDirectory` itself keeps its choice. Without git at all, the task fails, when it
 * runs, with a message that says so instead of the plugin's "not a git root directory".
 */
internal fun GenerateAppVersionInfo.useCheckout(checkout: GitCheckout, versioning: AppVersioningExtension) {
    if (versioning.gitRootDirectory.isPresent || versioning.bareGitRepoDirectory.isPresent) return
    when (checkout) {
        GitCheckout.Repository -> Unit
        is GitCheckout.Linked -> {
            gitRefsDirectory.set(checkout.refs)
            gitHead.set(checkout.head)
        }
        is GitCheckout.None -> {
            val message = noGitMessage(name, checkout.reason)
            doFirst { throw GradleException(message) }
        }
    }
}

internal fun noGitMessage(taskName: String, reason: String): String =
    "$taskName can't version this build: $reason. Release builds are versioned from git tags, so build from a git " +
        "clone (or a worktree of one) with its tags."

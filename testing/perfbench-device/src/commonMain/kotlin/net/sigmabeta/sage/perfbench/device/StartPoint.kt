package net.sigmabeta.sage.perfbench.device

/** How a Scenario reaches its screen. */
sealed interface StartPoint {
    /** The app's launcher intent: how Home is opened, and what a startup measures. */
    data object Launcher : StartPoint

    /** The app's own deep link `<scheme>://<route>`, so navigation UI is never part of the measured surface. */
    data class DeepLink(val route: String) : StartPoint
}

/** A short name for logs and failure messages: `launcher`, or the deep link's route. */
val StartPoint.label: String
    get() = when (this) {
        StartPoint.Launcher -> "launcher"
        is StartPoint.DeepLink -> route
    }

private const val NEW_CLEAN_TASK = "0x10008000" // FLAG_ACTIVITY_NEW_TASK | FLAG_ACTIVITY_CLEAR_TASK

/**
 * The shell command that starts [start] in [targetPackage] in a fresh task, so each iteration begins
 * from a clean task instead of restoring the previous scroll position.
 *
 * A shell `am start -W` rather than `MacrobenchmarkScope.startActivityAndWait`: the latter also polls
 * `dumpsys gfxinfo` for a new frame and fails on some devices that never report one, even though
 * the activity is up. `-W` still waits for the start to be accepted; a Scenario's own landing wait
 * is the real completion signal.
 *
 * Deep links name the package explicitly (`-p`), so they resolve to the benchmarked build even when
 * another build of the app (a different suffix) registers the same scheme. [extras] are string extras
 * (an app's benchmark-only launch hooks). No shell quotes surround the URI: `executeShellCommand` does
 * not strip them, so they would become part of the data and the intent would stop resolving; a route
 * has no shell metacharacters.
 */
fun launchCommand(
    targetPackage: String,
    scheme: String?,
    extras: Map<String, String>,
    start: StartPoint,
    launcherActivity: String? = null,
): String {
    val extraArgs = extras.entries.joinToString(separator = "") { " --es ${it.key} ${it.value}" }
    return when (start) {
        StartPoint.Launcher -> {
            requireNotNull(launcherActivity) { "A launcher start needs BenchApp.launcherActivity" }
            // Explicit component: `-p` alone is an implicit start, which Android resolves with
            // MATCH_DEFAULT_ONLY, and launcher activities do not declare CATEGORY_DEFAULT.
            "am start -W -f $NEW_CLEAN_TASK -a android.intent.action.MAIN " +
                "-c android.intent.category.LAUNCHER$extraArgs -n $targetPackage/$launcherActivity"
        }

        is StartPoint.DeepLink -> {
            requireNotNull(scheme) { "A deep-link start needs BenchApp.deepLinkScheme" }
            "am start -W -f $NEW_CLEAN_TASK -a android.intent.action.VIEW$extraArgs " +
                "-d $scheme://${start.route} -p $targetPackage"
        }
    }
}

/**
 * The failure an `am start` printed, or null when it started. `am` exits 0 even when it could not
 * resolve or start the intent, so its `Error:` output is the only signal before a landing wait times out.
 */
fun launchFailure(output: String): String? = output.takeIf { "Error:" in it }?.trim()

package net.sigmabeta.sage.perfbench.device

import kotlinx.serialization.json.JsonObject

/**
 * Everything about the benchmarked app that the library cannot know. The library names no app: a
 * consumer supplies these, plus its Scenarios.
 *
 * @property targetPackage the installed package that is measured. It may carry a build-type suffix
 *   (`<id>.benchmark`); every launch and the version lookup use it as given.
 * @property deepLinkScheme the scheme of the app's own deep links, for [StartPoint.DeepLink].
 * @property launcherActivity the fully-qualified launcher activity class, for [StartPoint.Launcher]. It is
 *   started by explicit component: an implicit launcher start does not resolve, since launcher
 *   activities do not declare the default category.
 * @property launchExtras string extras added to every launch (an app's benchmark-only hooks, such as
 *   asking it to sign in a demo account).
 * @property fixtureHash names the data a run measured, so a reader can tell whether two runs did
 *   the same work. Null for an app whose data is deterministic. Read when a result is written.
 * @property provenance the app's free-form record of where the run came from; never interpreted.
 */
class BenchApp(
    val targetPackage: String,
    val deepLinkScheme: String? = null,
    val launchExtras: Map<String, String> = emptyMap(),
    val fixtureHash: () -> String? = { null },
    val provenance: () -> JsonObject? = { null },
    val launcherActivity: String? = null,
) {
    fun launchCommand(start: StartPoint): String =
        launchCommand(targetPackage, deepLinkScheme, launchExtras, start, launcherActivity)
}

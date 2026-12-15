package net.sigmabeta.sage.android.firstcontent

import androidx.activity.ComponentActivity

/**
 * A reporter that calls [ComponentActivity.reportFullyDrawn] the first time it is invoked, or null
 * when [enabled] is false so a build that doesn't measure startup pays nothing.
 *
 * Each call makes a new reporter. Make one per activity instance: a new activity instance (a warm
 * launch, a relaunch, or a process restore) gets a fresh one and reports again. A configuration
 * change handled in place with `android:configChanges="allKnown"` keeps the same activity, so its
 * reporter is not reset for it. Provide it to `LocalFirstContentReporter`.
 */
fun ComponentActivity.firstContentReporter(enabled: Boolean): (() -> Unit)? =
    if (enabled) OnceReporter { reportFullyDrawn() } else null

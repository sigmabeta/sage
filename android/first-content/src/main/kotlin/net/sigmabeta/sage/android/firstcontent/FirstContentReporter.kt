package net.sigmabeta.sage.android.firstcontent

import androidx.activity.ComponentActivity

/**
 * A reporter that calls [ComponentActivity.reportFullyDrawn] the first time it is invoked, or null
 * when [enabled] is false so a build that doesn't measure startup pays nothing.
 *
 * Each call makes a new reporter. Make one per activity instance: a recreated activity (a warm
 * launch, a configuration change) gets a fresh one and reports again. Provide it to
 * `LocalFirstContentReporter`.
 */
fun ComponentActivity.firstContentReporter(enabled: Boolean): (() -> Unit)? =
    if (enabled) OnceReporter { reportFullyDrawn() } else null

package net.sigmabeta.sage.crash

import android.content.Context
import dev.zacsweers.metro.BindingContainer
import dev.zacsweers.metro.IntoSet
import dev.zacsweers.metro.Provides

/**
 * Adds an Android app's native crashes and ANRs to what the drain of [CrashBindings] sends. List it in
 * `bindingContainers` next to that; the graph provides the [Context].
 */
@BindingContainer
object ExitInfoCrashBindings {
    @Provides
    @IntoSet
    fun provideExitInfoCrashes(context: Context): CrashSource = ExitInfoCrashes(context)
}

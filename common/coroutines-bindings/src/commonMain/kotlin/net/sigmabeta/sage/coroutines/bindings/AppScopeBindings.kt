package net.sigmabeta.sage.coroutines.bindings

import dev.zacsweers.metro.BindingContainer
import dev.zacsweers.metro.Provides
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.CoroutineScope
import net.sigmabeta.sage.coroutines.SageDispatchers
import net.sigmabeta.sage.coroutines.appCoroutineScope
import net.sigmabeta.sage.di.AppScope

/**
 * Binds the app-lifetime [CoroutineScope] (with a `SupervisorJob`) from whatever [SageDispatchers]
 * the graph already provides. Not auto-contributed: a graph opts in by listing it in
 * `bindingContainers`.
 */
@BindingContainer
object AppScopeBindings {
    @Provides
    @SingleIn(AppScope::class)
    fun provideCoroutineScope(dispatchers: SageDispatchers): CoroutineScope = appCoroutineScope(dispatchers)
}

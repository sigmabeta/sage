package net.sigmabeta.sage.coroutines.bindings

import dev.zacsweers.metro.BindingContainer
import dev.zacsweers.metro.Provides
import dev.zacsweers.metro.SingleIn
import net.sigmabeta.sage.coroutines.SageDispatchers
import net.sigmabeta.sage.coroutines.jvm
import net.sigmabeta.sage.di.AppScope

/**
 * Binds [SageDispatchers.jvm] for desktop and server graphs. `Main` needs a UI dispatcher artifact
 * on the classpath (for example Swing) wherever `main` is used. Not auto-contributed: a graph opts
 * in by listing it in `bindingContainers`.
 */
@BindingContainer
object JvmDispatcherBindings {
    @Provides
    @SingleIn(AppScope::class)
    fun provideDispatchers(): SageDispatchers = SageDispatchers.jvm()
}

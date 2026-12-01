package net.sigmabeta.sage.coroutines.bindings

import dev.zacsweers.metro.BindingContainer
import dev.zacsweers.metro.DependencyGraph
import dev.zacsweers.metro.Provides
import dev.zacsweers.metro.SingleIn
import dev.zacsweers.metro.createGraph
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import net.sigmabeta.sage.coroutines.SageDispatchers
import net.sigmabeta.sage.di.AppScope
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

private val ownDispatcher = StandardTestDispatcher()

@BindingContainer
object OwnDispatchers {
    @Provides
    @SingleIn(AppScope::class)
    fun provideDispatchers(): SageDispatchers =
        SageDispatchers(ownDispatcher, ownDispatcher, ownDispatcher, ownDispatcher)
}

@SingleIn(AppScope::class)
@DependencyGraph(AppScope::class, bindingContainers = [JvmDispatcherBindings::class, AppScopeBindings::class])
interface FullGraph {
    val dispatchers: SageDispatchers
    val scope: CoroutineScope
}

@SingleIn(AppScope::class)
@DependencyGraph(AppScope::class, bindingContainers = [OwnDispatchers::class, AppScopeBindings::class])
interface OwnDispatchersGraph {
    val dispatchers: SageDispatchers
    val scope: CoroutineScope
}

class BindingsGraphTest {
    @Test
    fun jvmContainersProvideDispatchersAndScope() {
        val graph = createGraph<FullGraph>()

        assertEquals(Dispatchers.IO, graph.dispatchers.disk)
        assertTrue(graph.scope.coroutineContext[Job]!!.isActive)
    }

    @Test
    fun graphWithItsOwnDispatchersCanTakeOnlyTheScope() = runTest {
        val graph = createGraph<OwnDispatchersGraph>()

        assertSame(ownDispatcher, graph.dispatchers.computation)
        graph.scope.launch(CoroutineExceptionHandler { _, _ -> }) { error("boom") }
        ownDispatcher.scheduler.advanceUntilIdle()

        assertTrue(graph.scope.coroutineContext[Job]!!.isActive)
    }
}

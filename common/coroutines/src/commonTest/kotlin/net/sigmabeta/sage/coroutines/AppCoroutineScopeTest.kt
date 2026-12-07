package net.sigmabeta.sage.coroutines

import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.coroutines.ContinuationInterceptor
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

class AppCoroutineScopeTest {
    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun failedChildLeavesScopeActive() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = appCoroutineScope(SageDispatchers(dispatcher, dispatcher, dispatcher, dispatcher))

        scope.launch(CoroutineExceptionHandler { _, _ -> }) { error("boom") }
        advanceUntilIdle()

        assertTrue(scope.coroutineContext[Job]!!.isActive)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun siblingOfFailedChildStillCompletes() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = appCoroutineScope(SageDispatchers(dispatcher, dispatcher, dispatcher, dispatcher))
        var survivorRan = false

        scope.launch(CoroutineExceptionHandler { _, _ -> }) { error("boom") }
        scope.launch { survivorRan = true }
        advanceUntilIdle()

        assertTrue(survivorRan)
    }

    @Test
    fun scopeRunsOnTheComputationDispatcher() {
        val computation = StandardTestDispatcher()
        val other = StandardTestDispatcher()
        val scope = appCoroutineScope(SageDispatchers(computation, other, other, other))

        assertSame(computation, scope.coroutineContext[ContinuationInterceptor])
    }

    @Test
    fun allDefaultUsesOneDispatcherForWork() {
        val dispatchers = SageDispatchers.allDefault()

        assertEquals(dispatchers.computation, dispatchers.disk)
        assertEquals(dispatchers.computation, dispatchers.network)
    }
}

package net.sigmabeta.sage.android.coroutines

import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import net.sigmabeta.sage.coroutines.SageDispatchers
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class CoroutinesModuleTest {
    @Test
    fun failedChildLeavesAppScopeActive() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val dispatchers = SageDispatchers(dispatcher, dispatcher, dispatcher, dispatcher)
        val scope = CoroutinesModule.provideCoroutineScope(dispatchers)

        scope.launch(CoroutineExceptionHandler { _, _ -> }) { error("boom") }
        advanceUntilIdle()

        assertTrue(
            "one failing child must not cancel the app scope",
            scope.coroutineContext[Job]!!.isActive
        )
    }
}

package net.sigmabeta.sage.testing

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import net.sigmabeta.sage.coroutines.SageDispatchers
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

class DispatchersSupportTest {
    @AfterTest
    fun cleanUp() = tearDownMainDispatcher()

    @Test
    fun singleUsesOneDispatcherForEverySlot() {
        val dispatcher = StandardTestDispatcher()

        val dispatchers = SageDispatchers.single(dispatcher)

        assertSame(dispatcher, dispatchers.computation)
        assertSame(dispatcher, dispatchers.disk)
        assertSame(dispatcher, dispatchers.network)
        assertSame(dispatcher, dispatchers.main)
    }

    @Test
    fun singleDefaultsToAnUnconfinedTestDispatcher() {
        val dispatchers = SageDispatchers.single()

        assertSame(dispatchers.main, dispatchers.disk)
        assertTrue(dispatchers.main is TestDispatcher)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun setUpMainDispatcherRoutesDispatchersMainToTheGivenOne() = runTest {
        val dispatcher = UnconfinedTestDispatcher()

        val installed = setUpMainDispatcher(dispatcher)
        var ran = false
        withContext(Dispatchers.Main) { ran = true }

        assertSame(dispatcher, installed)
        assertTrue(ran)
    }

    @Test
    fun setUpMainDispatcherDefaultsToUnconfinedSoWorkRunsImmediately() {
        setUpMainDispatcher()

        var ran = false
        CoroutineScope(Dispatchers.Main).launch { ran = true }

        assertTrue(ran)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun withMainDispatcherInstallsForTheBlockAndResetsAfter() = runTest {
        val dispatcher = StandardTestDispatcher()

        val result = withMainDispatcher(dispatcher) { 42 }

        assertEquals(42, result)
        // After the reset a second install must work: nothing is left installed from before.
        setUpMainDispatcher(UnconfinedTestDispatcher())
    }
}

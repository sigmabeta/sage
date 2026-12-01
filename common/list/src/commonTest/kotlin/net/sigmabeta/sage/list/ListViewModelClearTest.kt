package net.sigmabeta.sage.list

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.appcomm.SageEvent
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class ListViewModelClearTest {
    private val dispatcher = StandardTestDispatcher()

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun eachKind(): Map<String, BareListViewModel> = mapOf(
        "no hooks" to TestListViewModel(dispatcher),
        "every hook" to FullListViewModel(dispatcher),
    )

    @Test
    fun `a cleared ViewModel ignores actions, updates and events`() = runTest(dispatcher) {
        eachKind().forEach { (kind, viewModel) ->
            val events = mutableListOf<SageEvent>()
            backgroundScope.launch { viewModel.uiEvents.collect { events += it } }
            runCurrent()
            viewModel.sendAction(SageAction.Resume)
            viewModel.emit(SageEvent.HideTopBar)
            runCurrent()

            viewModel.clear()
            viewModel.sendAction(SageAction.Pause)
            viewModel.sendAction(SageAction.Noop)
            viewModel.setCount(1)
            viewModel.setCountNow(2)
            viewModel.emit(SageEvent.ShowUiChrome)
            runCurrent()

            assertEquals(listOf<SageAction>(SageAction.Resume), viewModel.handled, kind)
            assertEquals(0, viewModel.state.value.count, kind)
            assertEquals(listOf<SageEvent>(SageEvent.HideTopBar), events, kind)
        }
    }

    @Test
    fun `clearing does not make up a Pause`() = runTest(dispatcher) {
        eachKind().forEach { (kind, viewModel) ->
            viewModel.sendAction(SageAction.Resume)
            advanceUntilIdle()

            viewModel.clear()
            advanceUntilIdle()

            assertEquals(listOf<SageAction>(SageAction.Resume), viewModel.handled, kind)
        }
    }

    @Test
    fun `a Pause that arrives after clearing is still logged`() = runTest(dispatcher) {
        val viewModel = FullListViewModel(dispatcher)
        viewModel.sendAction(SageAction.Resume)
        advanceUntilIdle()

        viewModel.clear()
        viewModel.sendAction(SageAction.Pause)

        assertEquals(
            listOf<SageAction>(SageAction.Resume, SageAction.Pause),
            viewModel.analytics.actions.map { it.first },
        )
    }

    @Test
    fun `actions and updates still waiting when it clears never run`() = runTest(dispatcher) {
        val viewModel = FullListViewModel(dispatcher)

        viewModel.sendAction(SageAction.Noop)
        viewModel.setCount(1)
        viewModel.clear()
        advanceUntilIdle()

        assertTrue(viewModel.handled.isEmpty())
        assertEquals(0, viewModel.state.value.count)
    }

    @Test
    fun `a state not yet rendered when it clears is never rendered`() = runTest(dispatcher) {
        val derived = mutableListOf<Int>()
        val viewModel = TestListViewModel(dispatcher) { derived += it }
        viewModel.uiStateActual.value
        advanceUntilIdle()

        viewModel.setCount(1)
        viewModel.clear()
        advanceUntilIdle()

        assertEquals("count 0", viewModel.uiStateActual.value.title.title)
        assertEquals(listOf(0), derived)
    }

    @Test
    fun `a first read after clearing still has the opening state`() = runTest(dispatcher) {
        val viewModel = TestListViewModel(dispatcher)

        viewModel.clear()

        assertEquals("count 0", viewModel.uiStateActual.value.title.title)
    }

    @Test
    fun `background work stops, including a load still being delayed`() = runTest(dispatcher) {
        var completed = false
        val running = TestListViewModel(dispatcher)
        val job = running.collectInBackground(
            flow<Unit> { awaitCancellation() }.onCompletion { completed = true },
        )
        var started = false
        val delayed = FullListViewModel(dispatcher, shouldDelay = true)
        delayed.collectInBackground(
            flow<Unit> { started = true },
        )
        runCurrent()

        running.clear()
        delayed.clear()
        advanceUntilIdle()

        assertTrue(completed)
        assertFalse(job.isActive)
        assertFalse(started)
        assertTrue(delayed.scheduler.coroutineScope.isActive)
    }

    @Test
    fun `work started after clearing does not run`() = runTest(dispatcher) {
        eachKind().forEach { (kind, viewModel) ->
            var started = false
            viewModel.clear()

            viewModel.collectInBackground(flow<Unit> { started = true })
            advanceUntilIdle()

            assertFalse(started, kind)
        }
    }
}

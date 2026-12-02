package net.sigmabeta.sage.list

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import net.sigmabeta.sage.appcomm.SageEvent
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class ListViewModelEventTest {
    private val dispatcher = StandardTestDispatcher()

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `an event sent with no collector is dropped and never replayed`() = runTest(dispatcher) {
        val viewModel = BareListViewModel()

        viewModel.emit(AppEvent.Opened(1L))
        val received = collect(viewModel.uiEvents)

        assertTrue(received.isEmpty())
        assertTrue(viewModel.uiEvents.replayCache.isEmpty())
    }

    @Test
    fun `an event that was delivered is not replayed to a later collector`() = runTest(dispatcher) {
        val viewModel = BareListViewModel()
        val first = collect(viewModel.uiEvents)
        viewModel.emit(AppEvent.Opened(1L))
        runCurrent()

        val second = collect(viewModel.uiEvents)

        assertEquals(listOf<SageEvent>(AppEvent.Opened(1L)), first)
        assertTrue(second.isEmpty())
    }

    @Test
    fun `an event reaches every current collector`() = runTest(dispatcher) {
        val viewModel = BareListViewModel()
        val first = collect(viewModel.uiEvents)
        val second = collect(viewModel.uiEvents)

        viewModel.emit(AppEvent.Opened(1L))
        runCurrent()

        assertEquals(listOf<SageEvent>(AppEvent.Opened(1L)), first)
        assertEquals(first, second)
    }

    @Test
    fun `events arrive in the order they were sent`() = runTest(dispatcher) {
        val viewModel = BareListViewModel()
        val received = collect(viewModel.uiEvents)

        val sent = listOf(AppEvent.Opened(1L), SageEvent.ShowUiChrome, AppEvent.Opened(2L), SageEvent.HideTopBar)
        sent.forEach {
            viewModel.emit(it)
            runCurrent()
        }

        assertEquals<List<SageEvent>>(sent, received)
    }

    @Test
    fun `a collector that falls behind still receives every event in order`() = runTest(dispatcher) {
        val viewModel = BareListViewModel()
        val received = mutableListOf<SageEvent>()
        backgroundScope.launch {
            viewModel.uiEvents.collect {
                received += it
                delay(SLOW_MILLIS)
            }
        }
        runCurrent()

        viewModel.emit(AppEvent.Opened(1L))
        runCurrent()
        (2L..4L).forEach { viewModel.emit(AppEvent.Opened(it)) }
        testScheduler.advanceTimeBy(SLOW_MILLIS * 4)

        assertEquals<List<SageEvent>>((1L..4L).map { AppEvent.Opened(it) }, received)
    }

    @Test
    fun `events sent while another is being delivered all arrive in order`() = runTest(dispatcher) {
        val viewModel = BareListViewModel()
        val burst: List<SageEvent> = (1L..BURST_SIZE).map { AppEvent.Opened(it) }
        val received = mutableListOf<SageEvent>()
        // An unconfined collector hands each event on as it is sent, the way an app forwards them
        // to its own dispatcher; delivering the first one sends the rest.
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.uiEvents.collect { event ->
                received += event
                if (event == burst.first()) burst.drop(1).forEach { viewModel.emit(it) }
            }
        }

        viewModel.emit(burst.first())
        advanceUntilIdle()

        assertEquals(burst, received)
    }

    @Test
    fun `a collector that subscribes while events wait for another one receives none of them`() =
        runTest(dispatcher) {
            val viewModel = BareListViewModel()
            val first = mutableListOf<SageEvent>()
            backgroundScope.launch {
                viewModel.uiEvents.collect {
                    first += it
                    delay(SLOW_MILLIS)
                }
            }
            runCurrent()
            (1L..3L).forEach { viewModel.emit(AppEvent.Opened(it)) }
            runCurrent()

            val late = collect(viewModel.uiEvents)
            testScheduler.advanceTimeBy(SLOW_MILLIS * 4)

            assertEquals<List<SageEvent>>((1L..3L).map { AppEvent.Opened(it) }, first)
            assertTrue(late.isEmpty())
            assertTrue(viewModel.uiEvents.replayCache.isEmpty())
        }

    private fun TestScope.collect(events: SharedFlow<SageEvent>): List<SageEvent> {
        val received = mutableListOf<SageEvent>()
        backgroundScope.launch { events.collect { received += it } }
        runCurrent()
        return received
    }

    private companion object {
        const val SLOW_MILLIS = 100L
        const val BURST_SIZE = 50L
    }
}

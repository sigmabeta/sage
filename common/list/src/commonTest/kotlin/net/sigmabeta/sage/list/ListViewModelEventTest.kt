package net.sigmabeta.sage.list

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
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
    fun `a collector that falls behind keeps only the newest waiting event`() = runTest(dispatcher) {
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

        assertEquals(listOf<SageEvent>(AppEvent.Opened(1L), AppEvent.Opened(4L)), received)
    }

    private fun TestScope.collect(events: SharedFlow<SageEvent>): List<SageEvent> {
        val received = mutableListOf<SageEvent>()
        backgroundScope.launch { events.collect { received += it } }
        runCurrent()
        return received
    }

    private companion object {
        const val SLOW_MILLIS = 100L
    }
}

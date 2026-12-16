package net.sigmabeta.sage.list

import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.coroutines.SageDispatchers
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class ListViewModelSchedulingTest {
    private val dispatcher = StandardTestDispatcher()
    private val threads = FakeThreads()

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `no dispatchers leaves the scheduler unset and derivation on the default dispatcher`() = runTest(dispatcher) {
        val viewModel = DefaultWiredViewModel(dispatchers = null)

        assertNull(viewModel.resolvedScheduler)
        assertSame(Dispatchers.Default, viewModel.resolvedDerivationDispatcher)
        assertEquals(DEFAULT_LOAD_DELAY_MILLIS, viewModel.resolvedLoadDelayMillis)
    }

    @Test
    fun `injected dispatchers build the default scheduler lazily over viewModelScope and the delay manager`() =
        runTest(dispatcher) {
            val injected = namedDispatchers()
            val delay = DelayManager.NONE
            val viewModel = DefaultWiredViewModel(injected, delay)

            val scheduler = viewModel.resolvedScheduler
            assertSame(injected, scheduler?.dispatchers)
            assertSame(delay, scheduler?.delayManager)
            assertSame(viewModel.viewModelScope, scheduler?.coroutineScope)
            assertSame(injected.computation, viewModel.resolvedDerivationDispatcher)
        }

    @Test
    fun `a subclass constructor parameter is ready when the lazy scheduler is first read in init`() =
        runTest(dispatcher) {
            val injected = namedDispatchers()
            val viewModel = InitReadingViewModel(injected)
            advanceUntilIdle()

            assertSame(injected, viewModel.schedulerAtInit?.dispatchers)
            assertEquals(listOf<SageAction>(SageAction.InitNoArgs), viewModel.handled)
        }

    @Test
    fun `default wiring posts actions and updates to main`() = runTest(dispatcher) {
        val handledOn = mutableListOf<String>()
        val updatedOn = mutableListOf<String>()
        val viewModel = object : DefaultWiredViewModel(namedDispatchers()) {
            override fun handleAction(action: SageAction) {
                handledOn += threads.current
                super.handleAction(action)
            }

            fun setCountTracking() = updateState {
                updatedOn += threads.current
                it.copy(count = 1)
            }
        }

        viewModel.sendAction(SageAction.Noop)
        viewModel.setCountTracking()

        assertTrue(viewModel.handled.isEmpty())
        assertEquals(0, viewModel.state.value.count)

        advanceUntilIdle()
        assertEquals(listOf<SageAction>(SageAction.Noop), viewModel.handled)
        assertEquals(listOf("main"), handledOn)
        assertEquals(1, viewModel.state.value.count)
        assertEquals(listOf("main"), updatedOn)
    }

    @Test
    fun `default wiring derives rows on the injected computation dispatcher`() = runTest(dispatcher) {
        val derivedOn = mutableListOf<Pair<Int, String>>()
        val viewModel = DefaultWiredViewModel(namedDispatchers()) { count ->
            derivedOn += count to threads.current
        }
        viewModel.uiStateActual.value
        advanceUntilIdle()

        viewModel.setCount(1)
        advanceUntilIdle()
        viewModel.setCount(2)
        advanceUntilIdle()

        assertEquals("count 2", viewModel.uiStateActual.value.title.title)
        assertEquals(listOf(0 to "caller", 1 to "computation", 2 to "computation"), derivedOn)
    }

    @Test
    fun `default wiring loads on the injected disk dispatcher`() = runTest(dispatcher) {
        val ranOn = mutableListOf<String>()
        val viewModel = DefaultWiredViewModel(namedDispatchers())

        viewModel.collectInBackground(
            flow {
                ranOn += threads.current
                emit(Unit)
            },
        )
        advanceUntilIdle()

        assertEquals(listOf("disk"), ranOn)
    }

    @Test
    fun `default wiring applies no delay unless the delay manager asks for one`() = runTest(dispatcher) {
        val viewModel = DefaultWiredViewModel(namedDispatchers(), DelayManager.NONE)

        assertEquals(0L, startTime(viewModel))
        assertSame(DelayManager.NONE, viewModel.resolvedScheduler?.delayManager)
        assertEquals(0L, viewModel.resolvedLoadDelayMillis)
    }

    @Test
    fun `a delay manager can keep the default delay without overriding delayMillis`() = runTest(dispatcher) {
        val delay = object : DelayManager {
            override fun shouldDelay() = true
        }
        val viewModel = DefaultWiredViewModel(plainDispatchers(), delay)

        assertEquals(DEFAULT_LOAD_DELAY_MILLIS, delay.delayMillis())
        assertEquals(DEFAULT_LOAD_DELAY_MILLIS, viewModel.resolvedLoadDelayMillis)
        assertEquals(DEFAULT_LOAD_DELAY_MILLIS, startTime(viewModel))
    }

    @Test
    fun `a delay manager can choose its own delay duration`() = runTest(dispatcher) {
        val delay = object : DelayManager {
            override fun shouldDelay() = true
            override fun delayMillis() = 1_500L
        }
        val viewModel = DefaultWiredViewModel(plainDispatchers(), delay)

        assertEquals(1_500L, viewModel.resolvedLoadDelayMillis)
        assertEquals(1_500L, startTime(viewModel))
    }

    @Test
    fun `a delay duration without shouldDelay does not delay a load`() = runTest(dispatcher) {
        val delay = object : DelayManager {
            override fun shouldDelay() = false
            override fun delayMillis() = 2_000L
        }
        val viewModel = DefaultWiredViewModel(plainDispatchers(), delay)

        assertEquals(2_000L, viewModel.resolvedLoadDelayMillis)
        assertEquals(0L, startTime(viewModel))
    }

    @Test
    fun `an explicit scheduler override replaces the default wiring`() = runTest(dispatcher) {
        val custom = object : SageScheduler {
            override val dispatchers = namedDispatchers()
            override val coroutineScope = backgroundScope
            override val delayManager = DelayManager.NONE
        }
        val injected = namedDispatchers()
        val viewModel = object : DefaultWiredViewModel(injected) {
            override val scheduler = custom
        }

        assertSame(custom, viewModel.resolvedScheduler)
        assertSame(injected.computation, viewModel.resolvedDerivationDispatcher)
    }

    private fun namedDispatchers() = SageDispatchers(
        computation = NamedDispatcher(dispatcher, "computation", threads),
        disk = NamedDispatcher(dispatcher, "disk", threads),
        network = NamedDispatcher(dispatcher, "network", threads),
        main = NamedDispatcher(dispatcher, "main", threads),
    )

    // Delay runs on the dispatcher's virtual-time support, which NamedDispatcher hides.
    private fun plainDispatchers() = SageDispatchers(
        computation = dispatcher,
        disk = dispatcher,
        network = dispatcher,
        main = dispatcher,
    )

    private fun TestScope.startTime(viewModel: DefaultWiredViewModel): Long {
        val begin = testScheduler.currentTime
        var startedAt = -1L
        viewModel.collectInBackground(
            flow {
                startedAt = testScheduler.currentTime
                emit(Unit)
            },
        )
        advanceTimeBy(60_000L)
        runCurrent()
        return startedAt - begin
    }

    private open class DefaultWiredViewModel(
        override val dispatchers: SageDispatchers?,
        override val delayManager: DelayManager = DelayManager.NONE,
        onDerive: (Int) -> Unit = {},
    ) : BareListViewModel(onDerive) {
        val resolvedScheduler get() = scheduler
        val resolvedDerivationDispatcher get() = derivationDispatcher
        val resolvedLoadDelayMillis get() = loadDelayMillis
    }

    private class InitReadingViewModel(
        override val dispatchers: SageDispatchers,
    ) : BareListViewModel() {
        val schedulerAtInit = scheduler

        init {
            sendAction(SageAction.InitNoArgs)
        }
    }
}

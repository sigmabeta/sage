package net.sigmabeta.sage.list

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import net.sigmabeta.sage.coroutines.SageDispatchers
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalCoroutinesApi::class)
class ListViewModelBackgroundTest {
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
    fun `a load starts at once unless the delay manager asks for a delay`() = runTest(dispatcher) {
        assertEquals(0L, startTime(FullListViewModel(dispatcher, shouldDelay = false)))
        assertEquals(5_000L, startTime(FullListViewModel(dispatcher, shouldDelay = true)))
    }

    @Test
    fun `an app can set its own delay`() = runTest(dispatcher) {
        val viewModel = object : FullListViewModel(dispatcher, shouldDelay = true) {
            override val loadDelayMillis = 2_000L
        }

        assertEquals(2_000L, startTime(viewModel))
    }

    @Test
    fun `a single load can opt out of the delay`() = runTest(dispatcher) {
        val viewModel = object : FullListViewModel(dispatcher, shouldDelay = true) {
            fun collectAtOnce(values: MutableList<Int>) =
                flowOf(1).onEach { values += it }.runInBackground(shouldDelay = false)
        }
        val values = mutableListOf<Int>()

        viewModel.collectAtOnce(values)
        runCurrent()

        assertEquals(listOf(1), values)
    }

    @Test
    fun `a load runs on the disk dispatcher, or the derivation dispatcher with no scheduler`() = runTest(dispatcher) {
        val threads = FakeThreads()
        fun named(name: String) = NamedDispatcher(dispatcher, name, threads)
        val scheduled = object : FullListViewModel(named("derivation")) {
            override val scheduler = schedulerWith(
                SageDispatchers(
                    computation = named("computation"),
                    disk = named("disk"),
                    network = named("network"),
                    main = named("main"),
                ),
            )
        }
        val bare = TestListViewModel(named("derivation"))
        val ranOn = mutableListOf<String>()
        val load = flow {
            ranOn += threads.current
            emit(Unit)
        }

        scheduled.collectInBackground(load)
        runCurrent()
        bare.collectInBackground(load)
        runCurrent()

        assertEquals(listOf("disk", "derivation"), ranOn)
    }

    private fun TestScope.startTime(viewModel: BareListViewModel): Long {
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
}

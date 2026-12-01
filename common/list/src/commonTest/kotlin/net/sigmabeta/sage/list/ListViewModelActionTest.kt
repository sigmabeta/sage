package net.sigmabeta.sage.list

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import net.sigmabeta.sage.analytics.AnalyticsScreen
import net.sigmabeta.sage.appcomm.SageAction
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class ListViewModelActionTest {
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
    fun `only foreground transitions reach the screen and analytics`() = runTest(dispatcher) {
        val cases = listOf(
            listOf(RESUME) to listOf(RESUME),
            listOf(RESUME, RESUME, RESUME) to listOf(RESUME),
            listOf(RESUME, PAUSE, PAUSE) to listOf(RESUME, PAUSE),
            listOf(RESUME, PAUSE, RESUME) to listOf(RESUME, PAUSE, RESUME),
            listOf(RESUME, RESUME, PAUSE, PAUSE, RESUME, RESUME) to listOf(RESUME, PAUSE, RESUME),
            listOf(PAUSE) to emptyList(),
            listOf(PAUSE, RESUME) to listOf(RESUME),
            listOf(RESUME, SageAction.Noop, RESUME) to listOf(RESUME, SageAction.Noop),
            listOf(SageAction.Noop, SageAction.Noop) to listOf(SageAction.Noop, SageAction.Noop),
        )

        cases.forEach { (sent, expected) ->
            val viewModel = FullListViewModel(dispatcher)

            sent.forEach(viewModel::sendAction)
            advanceUntilIdle()

            assertEquals(expected, viewModel.handled, "handled after $sent")
            assertEquals(expected, viewModel.analytics.actions.map { it.first }, "logged after $sent")
        }
    }

    @Test
    fun `a title change that sends Resume again is not a new foreground entry`() = runTest(dispatcher) {
        val viewModel = FullListViewModel(dispatcher)
        val titles = mutableListOf<String?>()

        // What the list, grid and reorderable screens do: a Resume per distinct non-null title.
        fun render() {
            val title = viewModel.uiStateActual.value.title.title
            if (title != titles.lastOrNull()) {
                titles += title
                viewModel.sendAction(RESUME)
            }
        }
        viewModel.sendAction(RESUME)
        render()

        viewModel.setCount(1)
        advanceUntilIdle()
        render()
        advanceUntilIdle()

        assertEquals(listOf<String?>("count 0", "count 1"), titles)
        assertEquals(listOf(RESUME), viewModel.handled)
    }

    @Test
    fun `an app that overrides sendAction sees the Resumes that are dropped`() = runTest(dispatcher) {
        val seen = mutableListOf<SageAction>()
        val viewModel = object : FullListViewModel(dispatcher) {
            override fun sendAction(action: SageAction) {
                seen += action
                super.sendAction(action)
            }
        }

        viewModel.sendAction(RESUME)
        viewModel.sendAction(RESUME)
        advanceUntilIdle()

        assertEquals(listOf(RESUME, RESUME), seen)
        assertEquals(listOf(RESUME), viewModel.handled)
    }

    @Test
    fun `init actions are logged as screen views and the rest as actions`() = runTest(dispatcher) {
        val viewModel = FullListViewModel(dispatcher)
        val screenViews = listOf(
            SageAction.InitNoArgs,
            SageAction.InitWithId(1L),
            SageAction.InitWithString("arg"),
            SageAction.InitWithPageNumber(1L, 2L),
        )

        (screenViews + RESUME + SageAction.DeviceBack).forEach(viewModel::sendAction)

        assertEquals<List<Any>>(screenViews.map { it to AnalyticsScreen.SEARCH }, viewModel.analytics.screenViews)
        assertEquals<List<Any>>(
            listOf(RESUME to AnalyticsScreen.SEARCH, SageAction.DeviceBack to AnalyticsScreen.SEARCH),
            viewModel.analytics.actions,
        )
    }

    @Test
    fun `a screen with no identifier logs nothing`() = runTest(dispatcher) {
        val viewModel = FullListViewModel(dispatcher, screen = null)

        viewModel.sendAction(SageAction.InitNoArgs)
        viewModel.sendAction(SageAction.Noop)
        advanceUntilIdle()

        assertTrue(viewModel.analytics.screenViews.isEmpty())
        assertTrue(viewModel.analytics.actions.isEmpty())
        assertEquals(listOf(SageAction.InitNoArgs, SageAction.Noop), viewModel.handled)
    }

    @Test
    fun `with a scheduler actions and updates are posted to main in order`() = runTest(dispatcher) {
        val viewModel = FullListViewModel(dispatcher)

        viewModel.sendAction(SageAction.InitNoArgs)
        viewModel.increment()
        viewModel.sendAction(SageAction.Noop)
        assertTrue(viewModel.handled.isEmpty())
        assertEquals(0, viewModel.state.value.count)

        advanceUntilIdle()
        assertEquals(listOf(SageAction.InitNoArgs, SageAction.Noop), viewModel.handled)
        assertEquals(1, viewModel.state.value.count)
    }

    @Test
    fun `with a scheduler an init action sent while constructing sees a finished object`() = runTest(dispatcher) {
        val viewModel = SelfStartingViewModel(dispatcher)
        advanceUntilIdle()

        assertEquals(listOf("ready"), viewModel.seen)
    }

    @Test
    fun `updateStateNow applies at once even with a scheduler`() = runTest(dispatcher) {
        val viewModel = FullListViewModel(dispatcher)

        viewModel.setCountNow(5)

        assertEquals(5, viewModel.state.value.count)
    }

    @Test
    fun `posted and immediate updates combine`() = runTest(dispatcher) {
        val viewModel = FullListViewModel(dispatcher)

        viewModel.increment()
        viewModel.setCountNow(5)
        advanceUntilIdle()

        assertEquals(6, viewModel.state.value.count)
    }

    @Test
    fun `with no hooks actions and updates run on the caller at once`() = runTest(dispatcher) {
        val viewModel = BareListViewModel()

        viewModel.sendAction(SageAction.InitNoArgs)
        viewModel.increment()

        assertEquals(listOf<SageAction>(SageAction.InitNoArgs), viewModel.handled)
        assertEquals(1, viewModel.state.value.count)
    }

    private class SelfStartingViewModel(
        dispatcher: CoroutineDispatcher,
    ) : FullListViewModel(dispatcher) {
        init {
            sendAction(SageAction.InitNoArgs)
        }

        val seen = mutableListOf<String>()

        override fun handleAction(action: SageAction) {
            seen += "ready"
        }
    }

    private companion object {
        val RESUME: SageAction = SageAction.Resume
        val PAUSE: SageAction = SageAction.Pause
    }
}

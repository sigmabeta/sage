package net.sigmabeta.sage.ui.voyager

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import cafe.adriel.voyager.core.screen.Screen
import cafe.adriel.voyager.core.screen.ScreenKey
import cafe.adriel.voyager.navigator.CurrentScreen
import cafe.adriel.voyager.navigator.Navigator
import cafe.adriel.voyager.navigator.NavigatorDisposeBehavior
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotSame
import kotlin.test.assertSame
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class PerScreenViewModelStoreTest {
    private class TrackedViewModel : ViewModel() {
        var clearedCount = 0
            private set

        override fun onCleared() {
            clearedCount++
        }
    }

    /** A destination whose [argument] is part of its key, like any destination that takes arguments. */
    private class Destination(private val argument: String, private val log: Log) : Screen {
        override val key: ScreenKey = "destination-$argument"

        @Composable
        override fun Content() {
            WithPerScreenViewModelStore(this) {
                val viewModel = viewModel { TrackedViewModel() }
                log.seen.getOrPut(argument) { mutableListOf() }.add(viewModel)
            }
        }
    }

    private class Log {
        val seen = mutableMapOf<String, MutableList<TrackedViewModel>>()

        fun distinct(argument: String) = seen.getValue(argument).distinct()
    }

    @Test
    fun `one screen key keeps one ViewModel across recomposition and while covered by another screen`() =
        runComposeUiTest {
            val log = Log()
            lateinit var navigator: Navigator
            var tick by mutableStateOf(0)
            setContent {
                Navigator(Destination("a", log)) {
                    navigator = it
                    @Suppress("UNUSED_EXPRESSION")
                    tick
                    CurrentScreen()
                }
            }
            tick++
            waitForIdle()
            navigator.push(Destination("b", log))
            waitForIdle()
            tick++
            waitForIdle()
            navigator.pop()
            waitForIdle()

            val first = log.distinct("a")
            assertEquals(1, first.size, "one ViewModel for the screen across its whole stay")
            assertEquals(0, first.single().clearedCount, "not cleared while still in the stack")
        }

    @Test
    fun `popping a screen clears its ViewModel exactly once and a re-push builds a fresh one`() =
        runComposeUiTest {
            val log = Log()
            lateinit var navigator: Navigator
            setContent {
            Navigator(Destination("a", log)) {
                navigator = it
                CurrentScreen()
            }
        }
            navigator.push(Destination("b", log))
            waitForIdle()
            val popped = log.distinct("b").single()
            navigator.pop()
            waitForIdle()
            assertEquals(1, popped.clearedCount)

            navigator.push(Destination("b", log))
            waitForIdle()
            val fresh = log.seen.getValue("b").last()
            assertNotSame(popped, fresh)
            assertEquals(1, popped.clearedCount, "the old ViewModel is not cleared a second time")
            assertEquals(0, fresh.clearedCount)
        }

    @Test
    fun `a root's screen-scope store is one instance under any top screen and is released with the root`() =
        runComposeUiTest {
            val log = Log()
            val root = Destination("a", log)
            var shown by mutableStateOf(true)
            lateinit var navigator: Navigator
            val scoped = mutableListOf<TrackedViewModel>()
            setContent {
                if (shown) {
                    Navigator(root) {
                        navigator = it
                        val owner = rememberScreenScopeViewModelStoreOwner(root)
                        // Read again whichever screen is on top.
                        check(it.lastItem.key.isNotEmpty())
                        scoped += viewModel(viewModelStoreOwner = owner) { TrackedViewModel() }
                        CurrentScreen()
                    }
                }
            }
            waitForIdle()
            navigator.push(Destination("b", log))
            waitForIdle()
            navigator.pop()
            waitForIdle()

            val shared = scoped.distinct().single()
            assertEquals(0, shared.clearedCount)
            assertNotSame(shared, log.distinct("a").single(), "kept apart from the root's own store")

            shown = false
            waitForIdle()
            assertEquals(1, shared.clearedCount)
        }

    @Test
    fun `two arguments of one destination get two stores`() = runComposeUiTest {
        val log = Log()
        lateinit var navigator: Navigator
        setContent {
            Navigator(Destination("a", log)) {
                navigator = it
                CurrentScreen()
            }
        }
        navigator.push(Destination("b", log))
        waitForIdle()
        assertNotSame(log.distinct("a").single(), log.distinct("b").single())
        assertTrue(log.distinct("a").single().clearedCount == 0)
        assertSame(log.distinct("a").single(), log.seen.getValue("a").last())
    }

    @Test
    fun `popping a screen keeps the ViewModel of one whose key begins with its key`() = runComposeUiTest {
        val log = Log()
        lateinit var navigator: Navigator
        setContent {
            Navigator(Destination("10", log)) {
                navigator = it
                CurrentScreen()
            }
        }
        navigator.push(Destination("1", log))
        waitForIdle()
        navigator.pop()
        waitForIdle()

        assertEquals(1, log.distinct("1").single().clearedCount)
        assertEquals(0, log.distinct("10").single().clearedCount)
    }

    @Test
    fun `popping several screens at once clears the covered ones too`() = runComposeUiTest {
        val log = Log()
        lateinit var navigator: Navigator
        setContent {
            Navigator(Destination("a", log)) {
                navigator = it
                CurrentScreen()
            }
        }
        listOf("b", "c", "d").forEach {
            navigator.push(Destination(it, log))
            waitForIdle()
        }
        navigator.popUntil { it.key == "destination-a" }
        waitForIdle()

        assertEquals(listOf(0, 1, 1, 1), listOf("a", "b", "c", "d").map { log.distinct(it).single().clearedCount })
    }

    /** Two windows of one app compose the same shell, so their navigators have the same Voyager key. */
    @Test
    fun `the same screen in two windows has a ViewModel in each, cleared with its own window`() = runComposeUiTest {
        val logs = listOf(Log(), Log())
        val shown = mutableStateListOf(true, true)
        val navigators = arrayOfNulls<Navigator>(2)
        setContent {
            repeat(2) { window ->
                if (shown[window]) {
                    Navigator(Destination("a", logs[window]), key = "main") {
                        navigators[window] = it
                        CurrentScreen()
                    }
                }
            }
        }
        navigators.forEachIndexed { window, navigator -> navigator!!.push(Destination("b", logs[window])) }
        waitForIdle()
        fun cleared(window: Int) = listOf("a", "b").map { logs[window].distinct(it).single().clearedCount }
        assertNotSame(logs[0].distinct("b").single(), logs[1].distinct("b").single())

        shown[0] = false
        waitForIdle()
        assertEquals(listOf(1, 1), cleared(0))
        assertEquals(listOf(0, 0), cleared(1))
        shown[1] = false
        waitForIdle()
        assertEquals(listOf(1, 1), cleared(1))
    }

    @Test
    fun `a navigator that does not dispose what it replaces keeps the ViewModel of a hidden screen`() =
        runComposeUiTest {
            val log = Log()
            val a = Destination("a", log)
            val b = Destination("b", log)
            var shown by mutableStateOf(true)
            lateinit var navigator: Navigator
            setContent {
                // As Voyager's own TabNavigator does.
                val behavior = NavigatorDisposeBehavior(disposeSteps = false)
                if (shown) {
                    Navigator(screens = listOf(a), disposeBehavior = behavior) {
                        navigator = it
                        CurrentScreen()
                    }
                }
            }
            waitForIdle()
            listOf(b, a).forEach {
                navigator.replaceAll(it)
                waitForIdle()
            }
            assertEquals(0, log.distinct("a").single().clearedCount, "one view model across both visits")

            shown = false
            waitForIdle()
            listOf("a", "b").forEach { assertEquals(1, log.distinct(it).single().clearedCount, it) }
        }
}

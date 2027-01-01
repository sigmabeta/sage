package net.sigmabeta.sage.ui.tabshell

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import cafe.adriel.voyager.core.screen.Screen
import kotlinx.collections.immutable.toImmutableList
import net.sigmabeta.sage.appcomm.ActionSink
import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.components.ListModel
import net.sigmabeta.sage.list.ColumnType
import net.sigmabeta.sage.list.ListStateActual
import net.sigmabeta.sage.list.WidthClass
import net.sigmabeta.sage.ui.list.AdaptiveListScreen
import net.sigmabeta.sage.ui.list.ListScrollPosition
import net.sigmabeta.sage.ui.navscaffold.ShellNavItem
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** A scrolled list pane shared by two screens keeps its rows' bounds in every frame of push and pop. */
@OptIn(ExperimentalTestApi::class)
class SageTabShellSharedListPaneScrollTest {
    private class Row(override val dataId: Long) : ListModel() {
        override val columns = 1
    }

    private object NoSink : ActionSink {
        override fun sendAction(action: SageAction) = Unit
    }

    private class Harness(val position: ListScrollPosition) {
        var navigator: ShellNavigator? = null
    }

    private val items = (0L until 50L).map(::Row).toImmutableList()
    private val state = ListStateActual(columnType = ColumnType.One, listItems = items)

    private class PaneScreen(
        override val key: String,
        private val prefix: String,
        private val state: ListStateActual,
        private val position: ListScrollPosition,
    ) : Screen,
        SharedListPaneScreen {
        override val listPaneKey: String = "pane"

        @Composable
        override fun Content() {
            Box(Modifier.size(600.dp, 650.dp)) {
                AdaptiveListScreen(
                    state = state,
                    actionSink = NoSink,
                    showDebug = false,
                    widthClass = WidthClass.EXPANDED,
                    sideMargin = 0.dp,
                    modifier = Modifier.testTag("screen-$prefix"),
                    scrollPosition = position,
                ) { model, _, _, modifier, _ ->
                    Box(
                        modifier
                            .fillMaxWidth()
                            .height(40.dp)
                            .testTag("$prefix-row-${model.dataId}"),
                    )
                }
            }
        }
    }

    private class TestTab(key: String, root: Screen) :
        ShellTab(
            navItem = ShellNavItem(
                key = key,
                label = "Tab $key",
                icon = { Box(Modifier.size(24.dp)) },
            ),
            root = root,
        )

    private fun ComposeUiTest.showShell(root: Screen, position: ListScrollPosition): Harness {
        val harness = Harness(position)
        val tabs = listOf(TestTab("home", root))
        val topBar = ShellTopBarOptions(
            menuDescription = "Menu",
            backDescription = "Back",
            onMenu = null,
            actions = {
                val current = LocalShellNavigator.current
                SideEffect { harness.navigator = current }
            },
        )
        setContent {
            MaterialTheme {
                SageTabShell(tabs = tabs, widthClass = WidthClass.EXPANDED, topBar = topBar)
            }
        }
        settle()
        return harness
    }

    private fun ComposeUiTest.bounds(tag: String): Rect =
        onAllNodesWithTag(tag).fetchSemanticsNodes().first().boundsInRoot

    private fun ComposeUiTest.samplePaneFrames(
        baseline: Map<Long, Rect>,
        prefixes: List<String>,
    ): List<Pair<String, Rect>> {
        val seen = mutableListOf<Pair<String, Rect>>()
        repeat(FRAMES) {
            mainClock.advanceTimeByFrame()
            prefixes.forEach { prefix ->
                baseline.keys.forEach { id ->
                    val tag = "$prefix-row-$id"
                    onAllNodesWithTag(tag).fetchSemanticsNodes().forEach { node ->
                        seen += tag to node.boundsInRoot
                    }
                }
            }
        }
        return seen
    }

    private fun assertBaseline(samples: List<Pair<String, Rect>>, baseline: Map<Long, Rect>) {
        assertTrue(samples.isNotEmpty())
        samples.forEach { (tag, rect) ->
            val id = tag.substringAfterLast('-').toLong()
            assertEquals(baseline.getValue(id), rect, "$tag moved to $rect")
        }
    }

    @Test
    fun `a scrolled list pane keeps its rows' bounds in every frame across push and pop`() =
        runComposeUiTest {
            val position = ListScrollPosition()
            val root = PaneScreen("root", "root", state, position)
            val detail = PaneScreen("detail", "detail", state, position)
            val harness = showShell(root, position)

            onNodeWithTag("screen-root").performScrollToIndex(8)
            waitForIdle()
            assertEquals(8, position.firstVisibleItemIndex)
            val baseline = listOf(8L, 12L).associateWith { bounds("root-row-$it") }

            mainClock.autoAdvance = false
            runOnIdle { harness.navigator!!.push(detail) }
            val pushFrames = samplePaneFrames(baseline, listOf("root", "detail"))
            mainClock.autoAdvance = true
            settle()
            assertBaseline(pushFrames, baseline)
            assertTrue(pushFrames.any { it.first.startsWith("detail-row-") }, "the detail list arrived")
            assertEquals(baseline.getValue(8L), bounds("detail-row-8"))

            mainClock.autoAdvance = false
            runOnIdle { harness.navigator!!.back() }
            val popFrames = samplePaneFrames(baseline, listOf("root", "detail"))
            mainClock.autoAdvance = true
            settle()
            assertBaseline(popFrames, baseline)
            assertTrue(popFrames.any { it.first.startsWith("root-row-") }, "the root list returned")
            assertEquals(baseline.getValue(8L), bounds("root-row-8"))
        }

    private companion object {
        const val FRAMES = 30
    }
}

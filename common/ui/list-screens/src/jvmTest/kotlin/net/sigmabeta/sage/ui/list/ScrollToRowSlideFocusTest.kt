package net.sigmabeta.sage.ui.list

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.spring
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlinx.collections.immutable.toImmutableList
import net.sigmabeta.sage.appcomm.ActionSink
import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.components.ListModel
import net.sigmabeta.sage.list.ListScrollRequest
import net.sigmabeta.sage.list.ListStateActual
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * A list arriving while the previous screen slides out must still take focus for a visible row,
 * even when the outgoing screen still holds the focus on the first frame.
 *
 * Uses the first-generation Compose test, as `:testing:uitest-harness` does: the second-generation
 * test queues effects for the next clock step, which lets layout finish before focus is requested
 * and hides this frame-ordering fault.
 */
@OptIn(ExperimentalTestApi::class)
@Suppress("DEPRECATION") // The first-generation test drives the frame order that exposes the fault.
class ScrollToRowSlideFocusTest {
    private class Row(override val dataId: Long) : ListModel() {
        override val columns = 1
    }

    private object NoSink : ActionSink {
        override fun sendAction(action: SageAction) = Unit
    }

    private val items = (0L until 50L).map(::Row).toImmutableList()

    @Test
    fun `focus is taken on a later frame while the old screen slides out`() = runComposeUiTest {
        var showList by mutableStateOf(false)
        val request = ListScrollRequest(dataId = 3, onlyIfHidden = true, focus = true)
        val handled = mutableListOf<ListScrollRequest>()

        setContent {
            AnimatedContent(
                targetState = showList,
                transitionSpec = {
                    val spec = spring(
                        stiffness = Spring.StiffnessMediumLow,
                        visibilityThreshold = IntOffset.VisibilityThreshold,
                    )
                    slideInHorizontally(spec) { it } togetherWith slideOutHorizontally(spec) { -it }
                },
                label = "screen-slide",
            ) { isList ->
                if (isList) {
                    Box(Modifier.width(400.dp).height(768.dp)) {
                        ListScreen(
                            state = ListStateActual(listItems = items),
                            actionSink = NoSink,
                            showDebug = false,
                            sideMargin = 0.dp,
                            modifier = Modifier.testTag("list"),
                            scrollRequest = request,
                            onScrollRequestHandled = { handled += it },
                        ) { model, _, _, modifier, _ ->
                            Box(
                                modifier
                                    .fillMaxWidth()
                                    .height(40.dp)
                                    .testTag("row-${model.dataId}")
                                    .clickable {},
                            )
                        }
                    }
                } else {
                    Box(Modifier.width(400.dp).height(768.dp).testTag("old").focusable())
                }
            }
        }
        waitForIdle()
        onNodeWithTag("old").requestFocus()
        waitForIdle()
        onNodeWithTag("old").assertIsFocused()

        mainClock.autoAdvance = false
        runOnIdle { showList = true }
        repeat(10) { mainClock.advanceTimeByFrame() }
        mainClock.autoAdvance = true
        waitForIdle()

        onNodeWithTag("row-3").assertIsFocused()
        assertEquals(listOf(request), handled)
    }
}

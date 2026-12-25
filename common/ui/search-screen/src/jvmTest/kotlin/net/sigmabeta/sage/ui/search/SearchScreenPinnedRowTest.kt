package net.sigmabeta.sage.ui.search

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import kotlinx.collections.immutable.toImmutableList
import net.sigmabeta.sage.appcomm.ActionSink
import net.sigmabeta.sage.components.ListModel
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * A focused result stays composed after it scrolls out of view, and must not slide over the results
 * in view when the grid moves. Rows are 50dp high, 8dp apart, in a 300x500dp window.
 */
@OptIn(ExperimentalTestApi::class)
class SearchScreenPinnedRowTest {
    private class Row(override val dataId: Long) : ListModel() {
        override val columns = -1
    }

    private fun ComposeUiTest.rowTops(): Map<Int, Float> =
        onAllNodes(
            SemanticsMatcher("testTag starts with row-") {
                it.config.getOrNull(SemanticsProperties.TestTag)?.startsWith("row-") == true
            },
        ).fetchSemanticsNodes().mapNotNull { node ->
            val id = node.config.getOrNull(SemanticsProperties.TestTag)
                ?.removePrefix("row-")?.toIntOrNull()
            if (id != null && node.layoutInfo.isPlaced) id to node.positionInRoot.y else null
        }.toMap()

    /** Checks row 0 against a row that is wholly in view, and returns whether it belongs off-screen. */
    private fun ComposeUiTest.checkFirstRow(frame: String): Boolean {
        val scale = density.density
        val row = ROW * scale
        val gap = GAP * scale
        val window = WINDOW * scale
        val tops = rowTops()
        val expected = (1 until COUNT).firstNotNullOfOrNull { id ->
            tops[id]?.takeIf { it >= 0f && it + row <= window }?.let { it - id * (row + gap) }
        } ?: error("$frame: no row is wholly in view")
        val actual = checkNotNull(tops[0]) { "$frame: row 0 is no longer placed" }
        val offScreen = expected + row <= 0f
        if (offScreen) assertTrue(actual + row <= 1f, "$frame: row 0 belongs at $expected, but is drawn at $actual")
        return offScreen
    }

    @Test
    fun `a focused result stays off-screen while the grid scrolls`() = runComposeUiTest {
        var keyboardRequested = false
        var inputModes: InputModeManager? = null
        setContent {
            val manager = LocalInputModeManager.current
            inputModes = manager
            keyboardRequested = manager.requestInputMode(InputMode.Keyboard)
            MaterialTheme {
                Box(Modifier.width(300.dp).height(WINDOW.dp)) {
                    SearchScreen(
                        listItems = List(COUNT) { Row(it.toLong()) }.toImmutableList(),
                        query = "",
                        hint = "Search",
                        clearContentDescription = "Clear",
                        backContentDescription = "Back",
                        onQueryChange = {},
                        onClear = {},
                        onBack = {},
                        actionSink = ActionSink { },
                    ) { model, _, _, modifier, _ ->
                        Box(modifier.fillMaxWidth().height(ROW.dp).testTag("row-${model.dataId}").clickable { })
                    }
                }
            }
        }
        waitForIdle()
        assertTrue(
            keyboardRequested || inputModes?.inputMode == InputMode.Keyboard,
            "keyboard input mode was refused and inputMode is ${inputModes?.inputMode}",
        )
        onNodeWithTag("row-0").requestFocus()
        onNodeWithTag("row-0").assertIsFocused()
        waitForIdle()
        mainClock.autoAdvance = false

        // The scroll settles between notches, so each one starts with the rows at rest.
        val offScreenFrames = listOf(3f, -3f).sumOf { notch ->
            (0 until NOTCHES).sumOf { index ->
                onNodeWithTag(SEARCH_GRID_TAG).performMouseInput {
                    moveTo(center)
                    scroll(notch)
                }
                (0 until SETTLE_FRAMES).count { frame ->
                    mainClock.advanceTimeByFrame()
                    checkFirstRow("notch $index of $notch frame $frame")
                }
            }
        }
        mainClock.autoAdvance = true
        waitForIdle()
        onNodeWithTag("row-0").assertIsFocused()
        assertTrue(offScreenFrames > NOTCHES, "row 0 was off-screen for $offScreenFrames frames")
    }

    private companion object {
        const val COUNT = 40
        const val ROW = 50f
        const val GAP = 8f
        const val WINDOW = 500f
        const val NOTCHES = 12
        const val SETTLE_FRAMES = 24
    }
}

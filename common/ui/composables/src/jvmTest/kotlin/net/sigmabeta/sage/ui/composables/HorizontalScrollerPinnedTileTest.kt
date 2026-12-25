package net.sigmabeta.sage.ui.composables

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.test.ScrollWheel
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import kotlinx.collections.immutable.toImmutableList
import net.sigmabeta.sage.appcomm.ActionSink
import net.sigmabeta.sage.components.HorizontalScrollerListModel
import net.sigmabeta.sage.components.ListModel
import net.sigmabeta.sage.ui.MapStringProvider
import net.sigmabeta.sage.ui.SageComponentStrings
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * A focused tile stays composed after it scrolls out of view, and must not slide over the tiles in
 * view when the scroller moves. Tiles are 50dp wide, 8dp apart, in a 300dp window.
 */
@OptIn(ExperimentalTestApi::class)
class HorizontalScrollerPinnedTileTest {
    private class Tile(override val dataId: Long) : ListModel() {
        override val columns = 1
    }

    private val tiles = List(COUNT) { Tile(it.toLong()) }.toImmutableList()

    private val renderers = SageRenderers(
        contentFor = { model ->
            if (model is Tile) {
                { _, _, _, modifier, _ ->
                    // The modifier already carries the model type's tag, so the tile's own goes inside.
                    Box(modifier) {
                        Box(Modifier.size(TILE.dp).testTag("tile-${model.dataId}").clickable { })
                    }
                }
            } else {
                null
            }
        },
    )

    private fun ComposeUiTest.tileLefts(): Map<Int, Float> =
        onAllNodes(
            SemanticsMatcher("testTag starts with tile-") {
                it.config.getOrNull(SemanticsProperties.TestTag)?.startsWith("tile-") == true
            },
        ).fetchSemanticsNodes().mapNotNull { node ->
            val id = node.config.getOrNull(SemanticsProperties.TestTag)
                ?.removePrefix("tile-")?.toIntOrNull()
            if (id != null && node.layoutInfo.isPlaced) id to node.positionInRoot.x else null
        }.toMap()

    /** Checks tile 0 against a tile that is wholly in view, and returns whether it belongs off-screen. */
    private fun ComposeUiTest.checkFirstTile(frame: String): Boolean {
        val scale = density.density
        val tile = TILE * scale
        val gap = GAP * scale
        val window = WINDOW * scale
        val lefts = tileLefts()
        val expected = (1 until COUNT).firstNotNullOfOrNull { id ->
            lefts[id]?.takeIf { it >= 0f && it + tile <= window }?.let { it - id * (tile + gap) }
        } ?: error("$frame: no tile is wholly in view")
        val actual = checkNotNull(lefts[0]) { "$frame: tile 0 is no longer placed" }
        val offScreen = expected + tile <= 0f
        if (offScreen) assertTrue(actual + tile <= 1f, "$frame: tile 0 belongs at $expected, but is drawn at $actual")
        return offScreen
    }

    @Test
    fun `a focused tile stays off-screen while the scroller moves`() = runComposeUiTest {
        var keyboardRequested = false
        var inputModes: InputModeManager? = null
        setContent {
            val manager = LocalInputModeManager.current
            inputModes = manager
            keyboardRequested = manager.requestInputMode(InputMode.Keyboard)
            MaterialTheme {
                ProvideSageRenderers(MapStringProvider(SageComponentStrings.english) { it.toString() }, renderers) {
                    Box(Modifier.width(WINDOW.dp).testTag("scroller")) {
                        HorizontalScroller(
                            model = HorizontalScrollerListModel(0L, tiles),
                            actionSink = ActionSink { },
                            showDebug = false,
                            modifier = Modifier,
                            padding = PaddingValues(),
                        )
                    }
                }
            }
        }
        waitForIdle()
        assertTrue(
            keyboardRequested || inputModes?.inputMode == InputMode.Keyboard,
            "keyboard input mode was refused and inputMode is ${inputModes?.inputMode}",
        )
        onNodeWithTag("tile-0").requestFocus()
        onNodeWithTag("tile-0").assertIsFocused()
        waitForIdle()
        mainClock.autoAdvance = false

        // The scroll settles between notches, so each one starts with the rows at rest.
        val offScreenFrames = listOf(3f, -3f).sumOf { notch ->
            (0 until NOTCHES).sumOf { index ->
                onNodeWithTag("scroller").performMouseInput {
                    moveTo(center)
                    scroll(notch, ScrollWheel.Horizontal)
                }
                (0 until SETTLE_FRAMES).count { frame ->
                    mainClock.advanceTimeByFrame()
                    checkFirstTile("notch $index of $notch frame $frame")
                }
            }
        }
        mainClock.autoAdvance = true
        waitForIdle()
        onNodeWithTag("tile-0").assertIsFocused()
        assertTrue(offScreenFrames > NOTCHES, "tile 0 was off-screen for $offScreenFrames frames")
    }

    private companion object {
        const val COUNT = 40
        const val TILE = 50f
        const val GAP = 8f
        const val WINDOW = 300f
        const val NOTCHES = 12
        const val SETTLE_FRAMES = 24
    }
}

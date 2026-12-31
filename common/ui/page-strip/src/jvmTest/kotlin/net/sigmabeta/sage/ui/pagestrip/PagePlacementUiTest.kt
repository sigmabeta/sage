@file:OptIn(ExperimentalTestApi::class)

package net.sigmabeta.sage.ui.pagestrip

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

/** Moving the strip moves one layer: with hundreds of Pages, placing each of them every frame would be slow. */
class PagePlacementUiTest {
    @Test
    fun `a drag does not place the pages again`() = assertPagesStayPlaced {
        onNodeWithTag(VIEWPORT).performTouchInput { down(center) }
        repeat(FRAMES) {
            onNodeWithTag(VIEWPORT).performTouchInput { moveBy(Offset(-px(10.dp), 0f)) }
            waitForIdle()
        }
        onNodeWithTag(VIEWPORT).performTouchInput { up() }
        mainClock.advanceTimeBy(TAP_SETTLE_MS)
    }

    @Test
    fun `a Turn does not place the pages again`() = assertPagesStayPlaced { press(Key.DirectionRight) }

    @Test
    fun `a zoom does not place the pages again`() = assertPagesStayPlaced { strip -> zoomIn(strip, 2f) }

    /** Shows a wide strip on its third Page, runs [move], and checks that it moved without placing its Pages. */
    private fun assertPagesStayPlaced(move: ComposeUiTest.(Strip) -> Unit) = runComposeUiTest {
        val strip = showStrip(initialPage = 2, decoder = FlatColourDecoder(pageCount = 20))
        var placements = 0
        runOnUiThread { strip.state.strip.onPagesPlaced = { placements++ } }
        val start = announcedOffset()

        move(strip)
        waitForIdle()

        assertNotEquals(start, announcedOffset(), "the strip should have moved")
        assertEquals(0, placements, "times the Pages were placed again")
    }

    private companion object {
        const val FRAMES = 20
    }
}

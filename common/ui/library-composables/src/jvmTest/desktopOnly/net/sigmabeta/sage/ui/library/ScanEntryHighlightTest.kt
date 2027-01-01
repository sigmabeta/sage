package net.sigmabeta.sage.ui.library

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.v2.runComposeUiTest
import net.sigmabeta.sage.components.RowImageShape
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/** What a focused entry looks like: the whole tile is highlighted, and the rest of the card is not. */
@OptIn(ExperimentalTestApi::class)
class ScanEntryHighlightTest {
    @Test
    fun focusHighlightsTheWholeTileAndNothingElse() = RowImageShape.entries.forEach { shape ->
        runComposeUiTest {
            setContent {
                ScanCard(
                    runningCard(entry(2L, "Europe", shape = shape), entry(1L, "Asia", shape = shape)),
                    actionSink = { },
                )
            }
            val tile = onNodeWithText("Europe").fetchSemanticsNode().boundsInRoot
            val card = onNodeWithTag(CARD).fetchSemanticsNode().boundsInRoot
            val middle = tile.center.y - card.top
            val inside = listOf(
                Offset(tile.left + 2, middle),
                Offset(tile.right - 2, middle),
                Offset(tile.center.x, tile.top - card.top - 2),
                Offset(tile.center.x, tile.bottom - card.top + 2),
            )
            val outside = listOf(
                Offset(tile.left - 3, middle),
                Offset(tile.right + 3, middle),
                // The corners are rounded.
                Offset(tile.left + 1, tile.bottom - card.top + 3),
            )
            val before = pixels(inside + outside)

            onNodeWithText("Europe").requestFocus()
            waitForIdle()
            val after = pixels(inside + outside)

            inside.indices.forEach { assertNotEquals(before[it], after[it], "$shape at ${inside[it]}") }
            assertEquals(before.drop(inside.size), after.drop(inside.size), "$shape, outside the tile")
        }
    }

    /** Clipping the tile to its highlight would cut the shadow of the picture at the tile's top edge. */
    @Test
    fun theShadowOfThePictureReachesOutOfTheTile() = runComposeUiTest {
        setContent { ScanCard(runningCard(entry(1L, "Europe", newest = true)), actionSink = { }) }
        val tile = onNodeWithText("Europe").fetchSemanticsNode().boundsInRoot
        val card = onNodeWithTag(CARD).fetchSemanticsNode().boundsInRoot
        val (above, plain) = pixels(
            listOf(
                Offset(tile.center.x, tile.top - card.top - 1),
                Offset(card.right - 40, tile.top - card.top - 1),
            ),
        )

        assertTrue(above != plain, "no shadow above the picture: $above")
    }

    private fun ComposeUiTest.pixels(at: List<Offset>): List<Color> {
        val map = onNodeWithTag(CARD).captureToImage().toPixelMap()
        return at.map { map[it.x.toInt(), it.y.toInt()] }
    }
}

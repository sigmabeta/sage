@file:OptIn(ExperimentalTestApi::class)

package net.sigmabeta.sage.ui.imageviewer

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.swipeLeft
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** An image that is still loading, and one that failed. */
class ImageViewerLoadUiTest {
    private fun ViewerScene.awaitFailure() = ui.waitUntil(timeoutMillis = 5_000) {
        ui.onAllNodesWithText("Kaputt").fetchSemanticsNodes().isNotEmpty()
    }

    @Test
    fun `a loading image keeps its place, and can be left`() = runViewerTest {
        images.pending += "b"
        open(listOf(item("b", width = 200, height = 100), item("c")))
        val place = ui.onNodeWithTag(IMAGE_VIEWER_LOADING_TAG).fetchSemanticsNode()
        assertEquals(Rect(Offset(100f, 250f), Offset(300f, 350f)), place.boundsInRoot.translate(-origin()))

        touch { swipeLeft() }
        assertCurrent("c")
        awaitColor(BLUE)
    }

    private fun ViewerScene.origin() = stage.fetchSemanticsNode().boundsInRoot.topLeft

    @Test
    fun `a failed image says so and is loaded again`() = runViewerTest {
        images.failing += "b"
        open()
        awaitFailure()
        ui.onNodeWithText("Kaputt").assertIsDisplayed()

        images.failing.clear()
        ui.onNodeWithText("Nochmal").performClick()
        awaitColor(GREEN)
        assertEquals(listOf("b"), sent<ImageViewerAction.Retry>().map { it.key })
        assertEquals(emptyList(), sent<ImageViewerAction.BarsToggled>(), "the button's tap is its own")
    }

    @Test
    fun `the bars and moving still work on a failed image`() = runViewerTest {
        images.failing += "b"
        open()
        awaitFailure()
        touch { click(Offset(20f, 300f)) }
        assertTrue(state.barsVisible)
        touch { swipeLeft() }
        assertCurrent("c")
    }

    @Test
    fun `an image with another source under the same key is loaded in its place`() = runViewerTest {
        open()
        awaitColor(GREEN)
        items = listOf(item("a"), item("b").copy(source = item("c").source), item("c"))
        awaitColor(BLUE)
        assertCurrent("b")
    }
}

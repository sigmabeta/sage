package net.sigmabeta.sage.ui.pagestrip

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** A page strip opened on a Page past its document's end shows the last Page and reports it once it moves. */
@OptIn(ExperimentalTestApi::class)
class PageStripOutOfRangeUiTest {
    @Test
    fun `opened past the end, a zoom reset reports the real last page`() = runComposeUiTest {
        val strip = showStrip(initialPage = 7)
        assertTrue(isFullyVisible(4), "the last page is shown")

        zoomIn(strip, 2f)
        strip.scope.launch { strip.state.resetZoom() }
        mainClock.advanceTimeBy(TURN_SETTLE_MS)
        waitForIdle()

        assertEquals(4, strip.state.focusedPage)
        assertEquals(listOf(4), strip.focusChanges.toList())
    }

    @Test
    fun `opened past the end in a narrow viewport, a drag that springs back reports the real last page`() =
        runComposeUiTest {
            val strip = showStrip(initialPage = 7, width = 300.dp, height = 500.dp)

            drag(startX = 40.dp, endX = -40.dp, durationMillis = SLOW_DRAG_MS)

            assertEquals(4, strip.state.focusedPage)
            assertEquals(listOf(4), strip.focusChanges.toList())
        }
}

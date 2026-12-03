package net.sigmabeta.sage.ui.pagestrip

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The page strip over a flat-colour fake document of five portrait Pages, in a landscape viewport
 * where one Page fits fully at a time.
 */
@OptIn(ExperimentalTestApi::class)
class PageStripTest {
    private class Strip(val decoder: FlatColourDecoder) {
        lateinit var state: PageStripState
        val focusChanges = mutableStateListOf<Int>()
        var taps = 0
    }

    private fun ComposeUiTest.showStrip(initialPage: Int, decoder: FlatColourDecoder = FlatColourDecoder()): Strip {
        val strip = Strip(decoder)
        setContent {
            strip.state = rememberPageStripState(initialPage, onFocusedPageChange = { strip.focusChanges += it })
            Box(Modifier.size(400.dp, 300.dp).testTag(VIEWPORT)) {
                PageStrip(
                    state = strip.state,
                    decoder = strip.decoder,
                    onTap = { strip.taps++ },
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        waitForIdle()
        return strip
    }

    private fun ComposeUiTest.isFullyVisible(page: Int): Boolean {
        val viewport = onNodeWithTag(VIEWPORT).getUnclippedBoundsInRoot()
        val bounds = onNodeWithContentDescription("page ${page + 1}").getUnclippedBoundsInRoot()
        return bounds.within(viewport)
    }

    private fun DpRect.within(outer: DpRect): Boolean {
        val slack = 1.dp
        return left >= outer.left - slack && right <= outer.right + slack &&
            top >= outer.top - slack && bottom <= outer.bottom + slack
    }

    @Test
    fun `opening on a page focuses it and shows it whole`() = runComposeUiTest {
        // Not the middle Page, which a centred strip would show without any placement.
        val strip = showStrip(initialPage = 3)

        assertEquals(3, strip.state.focusedPage)
        assertTrue(isFullyVisible(3), "page 4 is fully visible")
        assertFalse(isFullyVisible(2), "page 3 is not")
        assertFalse(isFullyVisible(4), "page 5 is not")
    }

    private companion object {
        const val VIEWPORT = "viewport"
    }
}

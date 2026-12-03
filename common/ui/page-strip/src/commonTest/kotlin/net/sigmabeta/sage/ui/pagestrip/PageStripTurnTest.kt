package net.sigmabeta.sage.ui.pagestrip

import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Pages are 0-based in code and in these test names.
 *
 * Shared fixtures use a page aspect of 0.5 (a page twice as tall as wide), so with a viewport
 * 1000 tall a height-fitted Page is 500 wide.
 */
class PageStripTurnTest {
    @Test
    fun narrowForwardTurnMovesExactlyOnePage() {
        // Portrait viewport: 400 wide, so a Page fits the width and is 400 wide.
        val layout = PageStripLayout(pageCount = 5, pageAspect = 0.5f, viewportWidth = 400f, viewportHeight = 1000f)

        val result = turn(layout, offset = 400f, focusedPage = 1, direction = TurnDirection.FORWARD)

        assertPosition(StripPosition(offset = 800f, focusedPage = 2), result)
    }
}

internal fun assertPosition(expected: StripPosition, actual: StripPosition) {
    assertEquals(expected.focusedPage, actual.focusedPage, "focused page")
    assertEquals(expected.offset, actual.offset, OFFSET_TOLERANCE, "offset")
}

private const val OFFSET_TOLERANCE = 0.01f

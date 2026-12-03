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

    @Test
    fun wideForwardTurnWithThreePagesFittingCentresTheFirstPageNotFullyVisible() {
        // Pages are 500 wide, so three fit fully in 1500. Pages 0, 1 and 2 are visible.
        val layout = PageStripLayout(pageCount = 6, pageAspect = 0.5f, viewportWidth = 1500f, viewportHeight = 1000f)

        val result = turn(layout, offset = 0f, focusedPage = 0, direction = TurnDirection.FORWARD)

        // Page 3 is centred: it spans 1500..2000, so the viewport spans 1000..2500.
        assertPosition(StripPosition(offset = 1000f, focusedPage = 3), result)
    }

    @Test
    fun wideForwardTurnWithTwoPagesFittingCentresTheEdgeBeforeTheTarget() {
        // Pages are 500 wide, so two fit fully in 1000. Pages 0 and 1 are visible.
        val layout = PageStripLayout(pageCount = 6, pageAspect = 0.5f, viewportWidth = 1000f, viewportHeight = 1000f)

        val result = turn(layout, offset = 0f, focusedPage = 0, direction = TurnDirection.FORWARD)

        // The 1|2 edge at x = 1000 is centred, showing Pages 1 and 2.
        assertPosition(StripPosition(offset = 500f, focusedPage = 2), result)
    }
}

internal fun assertPosition(expected: StripPosition, actual: StripPosition) {
    assertEquals(expected.focusedPage, actual.focusedPage, "focused page")
    assertEquals(expected.offset, actual.offset, OFFSET_TOLERANCE, "offset")
}

private const val OFFSET_TOLERANCE = 0.01f

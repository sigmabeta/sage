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

    @Test
    fun backTurnFromTheEndWithTwoPagesFittingFocusesPage1AndCentresThe1To2Edge() {
        // The spec's example, 1-based: 2 Pages fit, a 4-Page Sheet scrolled to the end, a back
        // Turn focuses Page 2 and centres the 2|3 edge. Here 0-based: Page 1, edge 1|2.
        val layout = PageStripLayout(pageCount = 4, pageAspect = 0.5f, viewportWidth = 1000f, viewportHeight = 1000f)

        val result = turn(layout, offset = 1000f, focusedPage = 3, direction = TurnDirection.BACKWARD)

        // The 1|2 edge at x = 1000 is centred, showing Pages 1 and 2.
        assertPosition(StripPosition(offset = 500f, focusedPage = 1), result)
    }

    @Test
    fun wideBackwardTurnWithThreePagesFittingCentresTheLastPageNotFullyVisible() {
        // Viewport spans 1500..3000: Pages 3, 4 and 5 are visible.
        val layout = PageStripLayout(pageCount = 6, pageAspect = 0.5f, viewportWidth = 1500f, viewportHeight = 1000f)

        val result = turn(layout, offset = 1500f, focusedPage = 5, direction = TurnDirection.BACKWARD)

        // Page 2 (1000..1500) is centred: the viewport spans 500..2000.
        assertPosition(StripPosition(offset = 500f, focusedPage = 2), result)
    }

    @Test
    fun wideTurnFromAPartScrolledPositionSkipsPagesAlreadyFullyVisible() {
        // Two fit; the viewport spans 250..1250. Page 1 (500..1000) is fully visible, Page 2 peeks.
        val layout = PageStripLayout(pageCount = 6, pageAspect = 0.5f, viewportWidth = 1000f, viewportHeight = 1000f)

        val result = turn(layout, offset = 250f, focusedPage = 0, direction = TurnDirection.FORWARD)

        assertPosition(StripPosition(offset = 500f, focusedPage = 2), result)
    }

    @Test
    fun narrowTurnFromAPartScrolledPositionPlacesTheNextPageFully() {
        val layout = PageStripLayout(pageCount = 5, pageAspect = 0.5f, viewportWidth = 400f, viewportHeight = 1000f)

        val forward = turn(layout, offset = 560f, focusedPage = 1, direction = TurnDirection.FORWARD)
        val backward = turn(layout, offset = 560f, focusedPage = 1, direction = TurnDirection.BACKWARD)

        assertPosition(StripPosition(offset = 800f, focusedPage = 2), forward)
        assertPosition(StripPosition(offset = 0f, focusedPage = 0), backward)
    }

    @Test
    fun forwardTurnNearTheEndIsClampedToTheEndOfTheStrip() {
        // Viewport spans 1000..2500: Pages 2, 3 and 4 are visible, Page 5 is not.
        val layout = PageStripLayout(pageCount = 6, pageAspect = 0.5f, viewportWidth = 1500f, viewportHeight = 1000f)

        val result = turn(layout, offset = 1000f, focusedPage = 3, direction = TurnDirection.FORWARD)

        // Centring Page 5 would need offset 2000; the strip ends at 3000, so the offset stops at 1500.
        assertPosition(StripPosition(offset = 1500f, focusedPage = 5), result)
    }

    @Test
    fun backwardTurnNearTheStartIsClampedToTheStartOfTheStrip() {
        // Viewport spans 500..2000: Pages 1, 2 and 3 are visible, Page 0 is not.
        val layout = PageStripLayout(pageCount = 6, pageAspect = 0.5f, viewportWidth = 1500f, viewportHeight = 1000f)

        val result = turn(layout, offset = 500f, focusedPage = 3, direction = TurnDirection.BACKWARD)

        assertPosition(StripPosition(offset = 0f, focusedPage = 0), result)
    }

    @Test
    fun turnsOnAStripThatFitsEntirelyLeaveThePositionUnchanged() {
        // Two 500-wide Pages in a 1500 viewport: the strip is centred at offset -250.
        val layout = PageStripLayout(pageCount = 2, pageAspect = 0.5f, viewportWidth = 1500f, viewportHeight = 1000f)
        val start = StripPosition(offset = -250f, focusedPage = 0)

        assertPosition(start, turn(layout, start.offset, start.focusedPage, TurnDirection.FORWARD))
        assertPosition(start, turn(layout, start.offset, start.focusedPage, TurnDirection.BACKWARD))
    }

    @Test
    fun turnsOnAOnePageSheetLeaveThePositionUnchanged() {
        val layout = PageStripLayout(pageCount = 1, pageAspect = 0.5f, viewportWidth = 400f, viewportHeight = 1000f)

        assertPosition(StripPosition(0f, 0), turn(layout, 0f, 0, TurnDirection.FORWARD))
        assertPosition(StripPosition(0f, 0), turn(layout, 0f, 0, TurnDirection.BACKWARD))
    }

    @Test
    fun narrowTurnsPastEitherEndLeaveThePositionUnchanged() {
        val layout = PageStripLayout(pageCount = 3, pageAspect = 0.5f, viewportWidth = 400f, viewportHeight = 1000f)

        assertPosition(StripPosition(800f, 2), turn(layout, 800f, 2, TurnDirection.FORWARD))
        assertPosition(StripPosition(0f, 0), turn(layout, 0f, 0, TurnDirection.BACKWARD))
    }
}

internal fun assertPosition(expected: StripPosition, actual: StripPosition) {
    assertEquals(expected.focusedPage, actual.focusedPage, "focused page")
    assertEquals(expected.offset, actual.offset, OFFSET_TOLERANCE, "offset")
}

private const val OFFSET_TOLERANCE = 0.01f

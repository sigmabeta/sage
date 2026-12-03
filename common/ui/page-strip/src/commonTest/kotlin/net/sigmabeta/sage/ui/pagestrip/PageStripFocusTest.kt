package net.sigmabeta.sage.ui.pagestrip

import kotlin.test.Test
import kotlin.test.assertEquals

/** Pages are 0-based. A page aspect of 0.5 with a viewport 1000 tall gives 500-wide Pages. */
class PageStripFocusTest {
    /** One and a half Pages fit, so a scroll can leave one Page fully visible and the next peeking. */
    private val oneAndAHalf = PageStripLayout(
        pageCount = 6,
        pageAspect = 0.5f,
        viewportWidth = 750f,
        viewportHeight = 1000f,
    )

    @Test
    fun aPageThatBecomesFullyVisibleWhileTheNextPeeksIsFocused() {
        // 1-based: Page 3 fully visible with Page 4 peeking means Page 3 is focused. Here 0-based,
        // the viewport moves from 500..1250 to 800..1550: Page 2 (1000..1500) is now fully
        // visible and Page 3 (1500..2000) peeks.
        val focus = focusAfterScroll(oneAndAHalf, previousOffset = 500f, newOffset = 800f, focusedPage = 1)

        assertEquals(2, focus)
    }

    @Test
    fun aScrollThatRevealsNoWholePageKeepsTheFocus() {
        val narrow = PageStripLayout(pageCount = 5, pageAspect = 0.5f, viewportWidth = 400f, viewportHeight = 1000f)

        assertEquals(1, focusAfterScroll(narrow, previousOffset = 400f, newOffset = 600f, focusedPage = 1))
    }

    @Test
    fun aScrollThatDoesNotMoveKeepsTheFocus() {
        assertEquals(1, focusAfterScroll(oneAndAHalf, previousOffset = 500f, newOffset = 500f, focusedPage = 1))
    }

    @Test
    fun aBackwardScrollFocusesThePageItReveals() {
        // 800..1550 to 400..1150: Page 1 (500..1000) becomes fully visible.
        assertEquals(1, focusAfterScroll(oneAndAHalf, previousOffset = 800f, newOffset = 400f, focusedPage = 2))
    }

    @Test
    fun whenSeveralPagesAreRevealedTheOneFurthestInTheScrollDirectionIsFocused() {
        val threeFit = PageStripLayout(pageCount = 6, pageAspect = 0.5f, viewportWidth = 1500f, viewportHeight = 1000f)

        assertEquals(5, focusAfterScroll(threeFit, previousOffset = 0f, newOffset = 1500f, focusedPage = 0))
        assertEquals(0, focusAfterScroll(threeFit, previousOffset = 1500f, newOffset = 0f, focusedPage = 5))
    }

    @Test
    fun aPageThatStaysVisibleIsNotRefocused() {
        val threeFit = PageStripLayout(pageCount = 6, pageAspect = 0.5f, viewportWidth = 1500f, viewportHeight = 1000f)

        // 0..1500 to 400..1900: Pages 1 and 2 stay visible, nothing new is whole, Page 0 stays focused.
        assertEquals(0, focusAfterScroll(threeFit, previousOffset = 0f, newOffset = 400f, focusedPage = 0))
    }

    @Test
    fun whileZoomedThePageUnderTheViewportCentreIsFocused() {
        // At zoom 2 the 400-wide Pages are 800 wide in zoomed strip coordinates.
        val zoomed = PageStripLayout(
            pageCount = 5,
            pageAspect = 0.5f,
            viewportWidth = 400f,
            viewportHeight = 1000f,
            zoom = 2f,
        )

        // Centre at x = 1200, inside Page 1 (800..1600), even though Page 3 was focused.
        assertEquals(1, focusAfterScroll(zoomed, previousOffset = 2400f, newOffset = 1000f, focusedPage = 3))
        // Centre at x = 1700, inside Page 2 (1600..2400).
        assertEquals(2, focusAfterScroll(zoomed, previousOffset = 1000f, newOffset = 1500f, focusedPage = 1))
        // Centre at x = 200, inside Page 0.
        assertEquals(0, focusAfterScroll(zoomed, previousOffset = 1000f, newOffset = 0f, focusedPage = 1))
    }

    @Test
    fun aZoomWithinOnePercentOfTheFittedSizeCountsAsNotZoomed() {
        // At zoom 1.005 a Page is 402 wide, so none fits whole and none is revealed.
        val barelyZoomed = PageStripLayout(
            pageCount = 5,
            pageAspect = 0.5f,
            viewportWidth = 400f,
            viewportHeight = 1000f,
            zoom = 1.005f,
        )

        // Zoomed, the Page under the centre (x = 1200, Page 2) would be focused; not zoomed, Page 1 stays.
        assertEquals(1, focusAfterScroll(barelyZoomed, previousOffset = 400f, newOffset = 1000f, focusedPage = 1))
    }
}

package net.sigmabeta.sage.ui.pagestrip

import kotlin.test.Test
import kotlin.test.assertTrue

/** Pages are 0-based. A page aspect of 0.5 with a viewport 1000 tall gives 500-wide Pages. */
class PageStripPlacePageTest {
    @Test
    fun openingInANarrowViewportShowsTheRequestedPageExactly() {
        val layout = PageStripLayout(pageCount = 5, pageAspect = 0.5f, viewportWidth = 400f, viewportHeight = 1000f)

        assertPosition(StripPosition(offset = 800f, focusedPage = 2), placePage(layout, page = 2))
    }

    @Test
    fun openingWithThreePagesFittingCentresTheRequestedPage() {
        val layout = PageStripLayout(pageCount = 6, pageAspect = 0.5f, viewportWidth = 1500f, viewportHeight = 1000f)

        // Page 3 spans 1500..2000; centred, the viewport spans 1000..2500.
        assertPosition(StripPosition(offset = 1000f, focusedPage = 3), placePage(layout, page = 3))
    }

    @Test
    fun openingWithTwoPagesFittingCentresTheRequestedPagesLeftEdge() {
        val layout = PageStripLayout(pageCount = 6, pageAspect = 0.5f, viewportWidth = 1000f, viewportHeight = 1000f)

        // Page 2 starts at 1000; that edge is centred, showing Pages 1 and 2.
        assertPosition(StripPosition(offset = 500f, focusedPage = 2), placePage(layout, page = 2))
    }

    @Test
    fun openingNearEitherEndIsClamped() {
        val layout = PageStripLayout(pageCount = 6, pageAspect = 0.5f, viewportWidth = 1500f, viewportHeight = 1000f)

        assertPosition(StripPosition(offset = 0f, focusedPage = 0), placePage(layout, page = 0))
        assertPosition(StripPosition(offset = 1500f, focusedPage = 5), placePage(layout, page = 5))
    }

    @Test
    fun openingAShortStripCentresIt() {
        val layout = PageStripLayout(pageCount = 2, pageAspect = 0.5f, viewportWidth = 1500f, viewportHeight = 1000f)

        assertPosition(StripPosition(offset = -250f, focusedPage = 1), placePage(layout, page = 1))
    }

    @Test
    fun aRequestedPageOutsideTheSheetIsClampedToTheNearestPage() {
        val layout = PageStripLayout(pageCount = 3, pageAspect = 0.5f, viewportWidth = 400f, viewportHeight = 1000f)

        assertPosition(StripPosition(offset = 800f, focusedPage = 2), placePage(layout, page = 7))
        assertPosition(StripPosition(offset = 0f, focusedPage = 0), placePage(layout, page = -1))
    }

    @Test
    fun rotatingToLandscapeKeepsTheFocusedPageFullyVisible() {
        // Portrait: 400 x 1000, Page 3 focused at offset 1200. Landscape: 1000 x 400, so Pages are
        // 200 wide, five fit, and the 1200-wide strip can scroll 200.
        val landscape = PageStripLayout(pageCount = 6, pageAspect = 0.5f, viewportWidth = 1000f, viewportHeight = 400f)

        val result = placePage(landscape, page = 3)

        // Centring Page 3 (600..800) needs offset 200, which is also the end of the strip.
        assertPosition(StripPosition(offset = 200f, focusedPage = 3), result)
        assertTrue(landscape.isFullyVisible(3, result.offset))
    }

    @Test
    fun rotatingToPortraitShowsExactlyTheFocusedPage() {
        val portrait = PageStripLayout(pageCount = 6, pageAspect = 0.5f, viewportWidth = 400f, viewportHeight = 1000f)

        assertPosition(StripPosition(offset = 1600f, focusedPage = 4), placePage(portrait, page = 4))
    }
}

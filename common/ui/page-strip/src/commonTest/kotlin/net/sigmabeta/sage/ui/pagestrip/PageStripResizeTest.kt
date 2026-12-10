package net.sigmabeta.sage.ui.pagestrip

import kotlin.test.Test
import kotlin.test.assertTrue

/** Pages are 0-based. A page aspect of 0.5 gives Pages half as wide as the viewport is tall. */
class PageStripResizeTest {
    @Test
    fun aHeightChangeInANarrowViewportLeavesTheStripWhereItIs() {
        // 400 wide: Pages are 400 wide at any height from 800 up.
        val before = PageStripLayout(pageCount = 5, pageAspect = 0.5f, viewportWidth = 400f, viewportHeight = 1000f)
        val after = before.copy(viewportHeight = 900f)

        // Part-way between Pages 1 and 2, as a part swipe leaves it.
        assertPosition(StripPosition(offset = 530f, focusedPage = 1), resize(before, 530f, after, focusedPage = 1))
    }

    @Test
    fun aPartlyVisibleFocusedPageIsNotPulledBack() {
        // Pages grow from 300 to 330 wide in a 1000-wide viewport, three fully visible throughout.
        val before = PageStripLayout(pageCount = 8, pageAspect = 0.5f, viewportWidth = 1000f, viewportHeight = 600f)
        val after = before.copy(viewportHeight = 660f)

        // Page 2 (600..900) is cut off at 650; only the centre fraction is kept.
        val result = resize(before, 650f, after, focusedPage = 2)

        assertPosition(StripPosition(offset = 1150f / 2400f * 2640f - 500f, focusedPage = 2), result)
    }

    @Test
    fun aCentredPageStaysCentredAsPagesGrow() {
        val before = PageStripLayout(pageCount = 8, pageAspect = 0.5f, viewportWidth = 1000f, viewportHeight = 600f)
        val after = before.copy(viewportHeight = 660f)
        val centred = placePage(before, page = 4)

        val result = resize(before, centred.offset, after, focusedPage = 4)

        assertPosition(placePage(after, page = 4), result)
    }

    @Test
    fun aWholeFocusedPageNearAnEdgeIsHeldWhole() {
        val before = PageStripLayout(pageCount = 8, pageAspect = 0.5f, viewportWidth = 1000f, viewportHeight = 600f)
        val after = before.copy(viewportHeight = 660f)

        // Page 2 (600..900) sits 10 inside the left edge; keeping the centre fraction would put the
        // viewport at 1090 / 2400 * 2640 - 500 = 699 > 660, cutting it off, so it is held at 660.
        val result = resize(before, 590f, after, focusedPage = 2)

        assertPosition(StripPosition(offset = 660f, focusedPage = 2), result)
        assertTrue(after.isFullyVisible(2, result.offset))
    }

    @Test
    fun theStripIsClampedAtItsStart() {
        val before = PageStripLayout(pageCount = 8, pageAspect = 0.5f, viewportWidth = 1000f, viewportHeight = 660f)
        val after = before.copy(viewportHeight = 600f)

        // At the start, shrinking Pages would leave the centre fraction at a negative offset.
        assertPosition(StripPosition(offset = 0f, focusedPage = 0), resize(before, 0f, after, focusedPage = 0))
    }

    @Test
    fun aChangeInHowManyPagesFitPlacesTheFocusedPage() {
        // Portrait to landscape: one Page fits, then five.
        val portrait = PageStripLayout(pageCount = 6, pageAspect = 0.5f, viewportWidth = 400f, viewportHeight = 1000f)
        val landscape = PageStripLayout(pageCount = 6, pageAspect = 0.5f, viewportWidth = 1000f, viewportHeight = 400f)

        assertPosition(placePage(landscape, page = 3), resize(portrait, 1290f, landscape, focusedPage = 3))
    }

    @Test
    fun aHeightOnlyChangeAcrossHowManyPagesFitKeepsTheCentre() {
        // 1000 wide: Pages grow from 480 to 520 wide, so two fit fully, then one.
        val before = PageStripLayout(pageCount = 6, pageAspect = 0.5f, viewportWidth = 1000f, viewportHeight = 960f)
        val after = before.copy(viewportHeight = 1040f)

        // Pages 2 and 3 (960..1920) are whole around the centre at 1440, which keeps its fraction:
        // 1440 / 2880 * 3120 - 500 = 1060. Page 2 (now 1040..1560) would be cut off, so it's held
        // whole at 1040 rather than re-placed as placePage would (centred, at 800).
        val result = resize(before, 940f, after, focusedPage = 2)

        assertPosition(StripPosition(offset = 1040f, focusedPage = 2), result)
    }

    @Test
    fun whileZoomedOnlyTheCentreIsKeptAndClamped() {
        val before = PageStripLayout(
            pageCount = 5,
            pageAspect = 0.5f,
            viewportWidth = 400f,
            viewportHeight = 1000f,
            zoom = 2f,
        )
        val after = before.copy(viewportWidth = 450f)

        // Zoomed 2x, Pages grow from 800 to 900 wide and the strip from 4000 to 4500. The centre at
        // 900 keeps its fraction: 900 / 4000 * 4500 - 225 = 787.5. No Page is held whole.
        assertPosition(StripPosition(offset = 787.5f, focusedPage = 1), resize(before, 700f, after, focusedPage = 1))
    }
}

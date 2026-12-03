package net.sigmabeta.sage.ui.pagestrip

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Pages are 0-based. A page aspect of 0.5 with a viewport 1000 tall gives 500-wide Pages. */
class PageStripCanTurnTest {
    private val narrow = PageStripLayout(pageCount = 3, pageAspect = 0.5f, viewportWidth = 400f, viewportHeight = 1000f)
    private val wideTwoFit = PageStripLayout(
        pageCount = 4,
        pageAspect = 0.5f,
        viewportWidth = 1000f,
        viewportHeight = 1000f,
    )

    @Test
    fun bothDirectionsAreOpenInTheMiddleOfTheSheet() {
        assertTrue(canTurn(narrow, offset = 400f, focusedPage = 1, direction = TurnDirection.FORWARD))
        assertTrue(canTurn(narrow, offset = 400f, focusedPage = 1, direction = TurnDirection.BACKWARD))
    }

    @Test
    fun noTurnGoesPastEitherEnd() {
        assertFalse(canTurn(narrow, offset = 0f, focusedPage = 0, direction = TurnDirection.BACKWARD))
        assertFalse(canTurn(narrow, offset = 800f, focusedPage = 2, direction = TurnDirection.FORWARD))
    }

    @Test
    fun aWideStripAtItsEndCannotTurnForwardEvenWhenAnEarlierVisiblePageIsFocused() {
        // Viewport spans 1000..2000: Pages 2 and 3 are both visible, Page 2 is focused.
        assertFalse(canTurn(wideTwoFit, offset = 1000f, focusedPage = 2, direction = TurnDirection.FORWARD))
        assertTrue(canTurn(wideTwoFit, offset = 1000f, focusedPage = 2, direction = TurnDirection.BACKWARD))
    }

    @Test
    fun aTurnThatOnlyMovesFocusStillCounts() {
        // Already at the end showing Page 2, but Page 1 is still focused.
        assertTrue(canTurn(narrow, offset = 800f, focusedPage = 1, direction = TurnDirection.FORWARD))
    }

    @Test
    fun aOnePageSheetCannotTurn() {
        val layout = PageStripLayout(pageCount = 1, pageAspect = 0.5f, viewportWidth = 400f, viewportHeight = 1000f)

        assertFalse(canTurn(layout, offset = 0f, focusedPage = 0, direction = TurnDirection.FORWARD))
        assertFalse(canTurn(layout, offset = 0f, focusedPage = 0, direction = TurnDirection.BACKWARD))
    }

    @Test
    fun aStripThatFitsEntirelyCannotTurn() {
        val layout = PageStripLayout(pageCount = 3, pageAspect = 0.5f, viewportWidth = 1600f, viewportHeight = 1000f)

        assertFalse(canTurn(layout, offset = -50f, focusedPage = 1, direction = TurnDirection.FORWARD))
        assertFalse(canTurn(layout, offset = -50f, focusedPage = 1, direction = TurnDirection.BACKWARD))
    }
}

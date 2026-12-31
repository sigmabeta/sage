package net.sigmabeta.sage.ui.imageviewer

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import kotlin.test.Test
import kotlin.test.assertEquals

class DragMeaningTest {
    private val display = Size(400f, 800f)
    private val fits = ImagePlace(Size(400f, 2000f), display)
    private val wide = ImagePlace(Size(1000f, 800f), display)

    private val toNext = Offset(-20f, 3f)
    private val toPrevious = Offset(20f, 3f)

    @Test
    fun `a sideways drag moves when the image fits the width`() {
        assertEquals(DragMeaning.MOVE, dragMeaning(fits, fits.opening, toNext))
        assertEquals(DragMeaning.MOVE, dragMeaning(fits, fits.opening, toPrevious))
    }

    @Test
    fun `an upright drag pans, wherever the image is`() {
        assertEquals(DragMeaning.PAN, dragMeaning(fits, fits.opening, Offset(5f, -20f)))
        assertEquals(DragMeaning.PAN, dragMeaning(wide, Offset(-600f, 0f), Offset(-5f, 20f)))
    }

    @Test
    fun `a sideways drag pans in the middle of a wider image`() {
        assertEquals(DragMeaning.PAN, dragMeaning(wide, Offset(-300f, 0f), toNext))
        assertEquals(DragMeaning.PAN, dragMeaning(wide, Offset(-300f, 0f), toPrevious))
    }

    @Test
    fun `a sideways drag moves only past the edge it started at`() {
        val atStart = Offset(0f, 0f)
        val atEnd = Offset(-600f, 0f)
        assertEquals(DragMeaning.MOVE, dragMeaning(wide, atStart, toPrevious))
        assertEquals(DragMeaning.PAN, dragMeaning(wide, atStart, toNext))
        assertEquals(DragMeaning.MOVE, dragMeaning(wide, atEnd, toNext))
        assertEquals(DragMeaning.PAN, dragMeaning(wide, atEnd, toPrevious))
    }

    @Test
    fun `a wider image can't be dragged past its other side in one drag`() {
        assertEquals(-400f..400f, moveRange(fits, toNext.x))
        assertEquals(-400f..0f, moveRange(wide, toNext.x))
        assertEquals(0f..400f, moveRange(wide, toPrevious.x))
    }

    private fun settle(dragged: Float, velocity: Float = 0f) =
        stepAfterDrag(dragged, width = 400f, velocity = velocity, flingVelocity = 100f)

    @Test
    fun `a slow release moves on past half the width`() {
        assertEquals(1, settle(dragged = -201f))
        assertEquals(0, settle(dragged = -199f))
        assertEquals(-1, settle(dragged = 201f))
        assertEquals(0, settle(dragged = 199f))
    }

    @Test
    fun `a fast release moves on whatever the distance`() {
        assertEquals(1, settle(dragged = -10f, velocity = -101f))
        assertEquals(-1, settle(dragged = 10f, velocity = 101f))
        assertEquals(0, settle(dragged = -10f, velocity = -99f))
    }

    @Test
    fun `a flick back returns, however far the drag went`() {
        assertEquals(0, settle(dragged = -350f, velocity = 101f))
        assertEquals(0, settle(dragged = 350f, velocity = -101f))
    }
}

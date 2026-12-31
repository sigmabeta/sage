package net.sigmabeta.sage.ui.imageviewer

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ImagePlaceTest {
    private val display = Size(400f, 800f)

    private fun place(width: Float, height: Float) = ImagePlace(image = Size(width, height), display = display)

    @Test
    fun `an image smaller than the display opens in its middle and can't be panned`() {
        val small = place(200f, 100f)
        assertEquals(Offset(100f, 350f), small.opening)
        assertEquals(Offset(100f, 350f), small.clamp(Offset(-50f, 700f)))
    }

    @Test
    fun `a taller image opens at its top and scrolls to its end`() {
        val tall = place(400f, 1000f)
        assertEquals(Offset(0f, 0f), tall.opening)
        assertEquals(Offset(0f, 0f), tall.clamp(Offset(30f, 10f)))
        assertEquals(Offset(0f, -200f), tall.clamp(Offset(0f, -900f)))
        assertEquals(Offset(0f, -120f), tall.clamp(Offset(0f, -120f)))
    }

    @Test
    fun `a wider image opens at its start and pans to its end`() {
        val wide = place(1000f, 400f)
        assertEquals(Offset(0f, 200f), wide.opening)
        assertEquals(Offset(-600f, 200f), wide.clamp(Offset(-2000f, 0f)))
    }

    @Test
    fun `an image that rounds to a hair over the display's width still fits it`() {
        assertFalse(place(400.4f, 800f).isWiderThanDisplay)
        assertTrue(place(401f, 800f).isWiderThanDisplay)
    }

    @Test
    fun `a change of scale keeps the point in the middle of the display`() {
        val fitted = place(400f, 1600f)
        val doubled = place(800f, 3200f)
        // The display's middle shows (200, 700) of the fitted image, which is (400, 1400) of the doubled one.
        assertEquals(Offset(-200f, -1000f), fitted.zoomAroundCentre(Offset(0f, -300f), to = doubled))
        assertEquals(Offset(0f, -300f), doubled.zoomAroundCentre(Offset(-200f, -1000f), to = fitted))
    }

    @Test
    fun `a change of scale stays inside the new image's bounds`() {
        val fitted = place(400f, 800f)
        val shrunk = place(200f, 400f)
        assertEquals(Offset(100f, 200f), fitted.zoomAroundCentre(Offset.Zero, to = shrunk))
    }

    @Test
    fun `an image left at its opening position is at the new one after a resize`() {
        val portrait = place(400f, 1600f)
        val landscape = ImagePlace(image = Size(400f, 1600f), display = Size(800f, 400f))
        assertEquals(Offset(200f, 0f), portrait.resizeTo(landscape, Offset.Zero))
    }

    @Test
    fun `a scrolled image keeps the point in the middle after a resize`() {
        val portrait = place(400f, 1600f)
        val landscape = ImagePlace(image = Size(400f, 1600f), display = Size(800f, 400f))
        // y 700 was in the middle of 800, and is now in the middle of 400.
        assertEquals(Offset(200f, -500f), portrait.resizeTo(landscape, Offset(0f, -300f)))
    }
}

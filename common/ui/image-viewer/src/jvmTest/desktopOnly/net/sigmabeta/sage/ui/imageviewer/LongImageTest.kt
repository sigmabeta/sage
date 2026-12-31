package net.sigmabeta.sage.ui.imageviewer

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.input.key.Key
import coil3.asImage
import kotlin.test.Test
import kotlin.test.assertEquals

/** An image higher than one band, on real pixels. */
class LongImageTest {
    /** Red, green and blue thirds, which meet inside the first band and the second. */
    private fun thirds(): ImageBitmap {
        val bitmap = ImageBitmap(WIDTH, HEIGHT_PX)
        val canvas = Canvas(bitmap)
        listOf(RED, GREEN, BLUE).forEachIndexed { index, color ->
            val top = index * HEIGHT_PX / 3f
            canvas.drawRect(Rect(0f, top, WIDTH.toFloat(), top + HEIGHT_PX / 3f), Paint().apply { this.color = color })
        }
        return bitmap
    }

    @Test
    fun `it is whole and in order, pixel for pixel`() = runViewerTest {
        images.serve("b", thirds().asSkiaBitmap().asImage())
        open(listOf(item("b", height = HEIGHT_PX)))
        awaitColor(RED)

        // The first two thirds meet at row 1500; the display starts at row 1200.
        ui.runOnIdle { state.panBy(Offset(0f, -1_200f)) }
        assertEquals(RED, colorAt(200, 299))
        assertEquals(GREEN, colorAt(200, 300))

        // The bands meet at row 2048, in the middle of the second third.
        ui.runOnIdle { state.panBy(Offset(0f, -600f)) }
        (245..251).forEach { assertEquals(GREEN, colorAt(200, it), "row $it") }

        press(Key.MoveEnd)
        assertEquals(BLUE, colorAt(200, HEIGHT - 1))
    }

    @Test
    fun `it fits the display when it is shrunk`() = runViewerTest {
        images.serve("b", thirds().asSkiaBitmap().asImage())
        open(listOf(item("b", height = HEIGHT_PX, startScale = 0.1f)))
        // 40 by 450, from row 75.
        awaitColor(GREEN)
        assertEquals(RED, colorAt(200, 80))
        assertEquals(BLUE, colorAt(200, 520))
        assertEquals(items.single().ground, colorAt(200, 530))
    }

    private companion object {
        const val HEIGHT_PX = 4_500
    }
}

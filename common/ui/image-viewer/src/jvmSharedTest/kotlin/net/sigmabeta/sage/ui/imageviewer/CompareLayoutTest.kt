package net.sigmabeta.sage.ui.imageviewer

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CompareLayoutTest {
    private fun arrangement(width: Int, height: Int) = arrangementFor(DpSize(width.dp, height.dp))

    @Test
    fun `the controls are two lines from 840 dp, and at the side of a low window`() {
        assertEquals(CompareArrangement.NARROW, arrangement(411, 891))
        assertEquals(CompareArrangement.NARROW, arrangement(839, 900))
        assertEquals(CompareArrangement.WIDE, arrangement(840, 900))
        assertEquals(CompareArrangement.WIDE, arrangement(840, 480))
        assertEquals(CompareArrangement.SIDE, arrangement(914, 479))
        assertEquals(CompareArrangement.SIDE, arrangement(600, 479))
        assertEquals(CompareArrangement.NARROW, arrangement(599, 479))
        assertEquals(144.dp, CompareArrangement.NARROW.controls)
        assertEquals(92.dp, CompareArrangement.WIDE.controls)
        assertEquals(360.dp, CompareArrangement.SIDE.controls)
    }

    @Test
    fun `tall images go side by side, each below its name`() {
        val panes = bothPanes(Size(411f, 891f), Size(411f, 635f), density = 1f, nameHeight = 32f)
        assertTrue(panes.isSideBySide)
        assertEquals(Rect(0f, 32f, 205f, 635f), panes.before)
        assertEquals(Rect(206f, 32f, 411f, 635f), panes.after)
    }

    @Test
    fun `wide images are stacked`() {
        val panes = bothPanes(Size(1_280f, 800f), Size(411f, 635f), density = 1f, nameHeight = 32f)
        assertFalse(panes.isSideBySide)
        assertEquals(Rect(0f, 32f, 411f, 317f), panes.before)
        assertEquals(Rect(0f, 349f, 411f, 634f), panes.after)
    }

    @Test
    fun `both panes are always of one size`() {
        for (width in 300..310) {
            for (image in listOf(Size(400f, 800f), Size(800f, 400f))) {
                val panes = bothPanes(image, Size(width.toFloat(), 501f), density = 1.5f, nameHeight = 48.5f)
                assertEquals(panes.before.size, panes.after.size)
                assertTrue(panes.after.right <= width && panes.after.bottom <= 501f)
            }
        }
    }

    @Test
    fun `a stage without room has panes all the same`() {
        val panes = bothPanes(Size(400f, 800f), Size(1f, 1f), density = 1f, nameHeight = 32f)
        assertTrue(panes.before.width >= 1f && panes.before.height >= 1f)
    }
}

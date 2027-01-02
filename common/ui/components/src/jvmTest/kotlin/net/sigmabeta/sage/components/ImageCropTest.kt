package net.sigmabeta.sage.components

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class ImageCropTest {
    @Test
    fun `a crop keeps its fractions`() {
        val crop = ImageCrop(left = 0.25f, top = 0.5f, width = 0.5f, height = 0.25f)

        assertEquals(0.25f, crop.left)
        assertEquals(0.5f, crop.top)
        assertEquals(0.5f, crop.width)
        assertEquals(0.25f, crop.height)
    }

    @Test
    fun `a crop allows a rounding error over the picture edge`() {
        val crop = ImageCrop(left = -0.001f, top = 0f, width = 0.501f, height = 1f)

        assertEquals(-0.001f, crop.left)
    }

    @Test
    fun `a crop needs a size`() {
        assertFailsWith<IllegalArgumentException> { ImageCrop(0f, 0f, 0f, 0.5f) }
        assertFailsWith<IllegalArgumentException> { ImageCrop(0f, 0f, 0.5f, 0f) }
        assertFailsWith<IllegalArgumentException> { ImageCrop(0f, 0f, -0.5f, 0.5f) }
    }

    @Test
    fun `a crop must lie inside the picture`() {
        assertFailsWith<IllegalArgumentException> { ImageCrop(left = -0.002f, top = 0f, width = 0.5f, height = 0.5f) }
        assertFailsWith<IllegalArgumentException> { ImageCrop(left = 0f, top = -0.002f, width = 0.5f, height = 0.5f) }
        assertFailsWith<IllegalArgumentException> {
            ImageCrop(left = 0.6f, top = 0f, width = 0.402f, height = 0.5f)
        }
        assertFailsWith<IllegalArgumentException> {
            ImageCrop(left = 0f, top = 0.6f, width = 0.5f, height = 0.402f)
        }
    }
}

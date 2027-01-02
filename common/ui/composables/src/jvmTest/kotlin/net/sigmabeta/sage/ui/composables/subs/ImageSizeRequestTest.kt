package net.sigmabeta.sage.ui.composables.subs

import coil3.size.Dimension
import coil3.size.Size as CoilSize
import net.sigmabeta.sage.components.GridImageSize
import net.sigmabeta.sage.components.ImageCrop
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ImageSizeRequestTest {
    @Test
    fun `without a crop the bucket follows the measured frame`() {
        assertEquals(
            ImageSizeRequest.Bucket(GridImageSize.Small),
            imageSizeRequest(CoilSize(150, 100), crop = null),
        )
        assertEquals(
            ImageSizeRequest.Bucket(GridImageSize.Medium),
            imageSizeRequest(CoilSize(300, 200), crop = null),
        )
        assertEquals(
            ImageSizeRequest.Bucket(GridImageSize.Large),
            imageSizeRequest(CoilSize(400, 300), crop = null),
        )
        assertEquals(
            ImageSizeRequest.Bucket(GridImageSize.XLarge),
            imageSizeRequest(CoilSize(784, 500), crop = null),
        )
    }

    @Test
    fun `a crop divides the frame by its fractions on the larger axis`() {
        val crop = ImageCrop(left = 0f, top = 0f, width = 0.5f, height = 0.25f)

        assertEquals(
            ImageSizeRequest.Bucket(GridImageSize.Large),
            imageSizeRequest(CoilSize(100, 100), crop),
        )
    }

    @Test
    fun `without a crop past the largest bucket keeps the largest bucket`() {
        val measured = CoilSize(2000, 1000)

        assertEquals(
            ImageSizeRequest.Bucket(GridImageSize.XLarge),
            imageSizeRequest(measured, crop = null),
        )
        assertEquals(CoilSize(784, 784), bucketedRequestSize(measured, crop = null))
    }

    @Test
    fun `a crop past the largest bucket loads the original`() {
        val measured = CoilSize(2000, 1000)
        val crop = ImageCrop(left = 0f, top = 0f, width = 0.5f, height = 0.5f)

        assertEquals(ImageSizeRequest.Original, imageSizeRequest(measured, crop))
        assertEquals(CoilSize.ORIGINAL, bucketedRequestSize(measured, crop))
    }

    @Test
    fun `an unbounded axis is ignored`() {
        val crop = ImageCrop(left = 0f, top = 0f, width = 0.5f, height = 0.5f)

        assertEquals(
            ImageSizeRequest.Bucket(GridImageSize.XLarge),
            imageSizeRequest(CoilSize(Dimension.Pixels(300), Dimension.Undefined), crop),
        )
        assertNull(imageSizeRequest(CoilSize(Dimension.Undefined, Dimension.Undefined), crop))
    }
}

package net.sigmabeta.sage.images.coil

import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.registerSkikoComposeImplementation
import kotlin.math.abs
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class BitmapGeneratorTest {
    /** Compose does this itself once it shows a window; a test that draws without one has to. */
    @OptIn(InternalComposeUiApi::class)
    @BeforeTest
    fun registerSkiko() = registerSkikoComposeImplementation()

    private fun ImageBitmap.pixels(): IntArray {
        val buffer = IntArray(width * height)
        readPixels(buffer)
        return buffer
    }

    @Test
    fun sameSourceProducesIdenticalPixels() {
        val first = BitmapGenerator.generateBitmap("same", 24, 16)
        val second = BitmapGenerator.generateBitmap("same", 24, 16)
        assertContentEquals(first.pixels(), second.pixels())
    }

    @Test
    fun differentSourcesProduceDifferentPixels() {
        val first = BitmapGenerator.generateBitmap("first", 24, 16)
        val second = BitmapGenerator.generateBitmap("second", 24, 16)
        assertFalse(first.pixels().contentEquals(second.pixels()))
    }

    @Test
    fun theBitmapHasTheRequestedSize() {
        val bitmap = BitmapGenerator.generateBitmap("sized", width = 30, height = 20)
        assertEquals(30, bitmap.width)
        assertEquals(20, bitmap.height)
    }

    @Test
    fun theDefaultSizeIsASeededSquare() {
        val bitmap = BitmapGenerator.generateBitmap("square")
        assertEquals(bitmap.width, bitmap.height)
        assertTrue(bitmap.width in MIN_SEEDED_SIZE until MAX_SEEDED_SIZE)
    }

    @Test
    fun oneDimensionMakesASquare() {
        val widthOnly = BitmapGenerator.generateBitmap("one", width = 18)
        assertEquals(18, widthOnly.width)
        assertEquals(18, widthOnly.height)

        val heightOnly = BitmapGenerator.generateBitmap("one", height = 21)
        assertEquals(21, heightOnly.width)
        assertEquals(21, heightOnly.height)
    }

    @Test
    fun sizeDoesNotChangeTheSeededColours() {
        val small = specFor("same-seed", width = 100, height = 100)
        val large = specFor("same-seed", width = 300, height = 200)
        assertEquals(small.colorTopLeft, large.colorTopLeft)
        assertEquals(small.colorTopRight, large.colorTopRight)
        assertEquals(small.colorBottomLeft, large.colorBottomLeft)
        assertEquals(small.colorBottomRight, large.colorBottomRight)
    }

    @Test
    fun anySourceObjectSeedsByItsHash() {
        val fromString = BitmapGenerator.generateBitmap("seed", 16, 16)
        val fromEqualString = BitmapGenerator.generateBitmap(String("seed".toCharArray()), 16, 16)
        assertContentEquals(fromString.pixels(), fromEqualString.pixels())
        assertNotEquals(
            fromString.pixels().toList(),
            BitmapGenerator.generateBitmap(42, 16, 16).pixels().toList(),
        )
    }

    @Test
    fun aOnePixelBitmapIsDrawn() {
        val bitmap = BitmapGenerator.generateBitmap("tiny", 1, 1)
        assertEquals(1, bitmap.width)
        assertEquals(1, bitmap.height)
    }

    @Test
    fun pixelsMatchTheRecordedArtwork() {
        // Recorded from the generators this one replaces; consumers' screenshot goldens depend on
        // them, so a change here is a golden re-record, not a refactor. A channel may be off by the
        // rounding another Skia build or CPU gives a gradient, and by no more.
        data class Case(val seed: String, val width: Int?, val height: Int?, val first: Int, val last: Int)
        listOf(
            Case("cover/42", 24, 16, 1433366317, 1760456982),
            Case("generated://cover/42", 1, 1, -1060809123, -1060809123),
            Case("album", 40, 40, 162172529, 1152670444),
            Case("seeded", null, null, 1859204375, 1044835022),
        ).forEach { case ->
            val pixels = BitmapGenerator.generateBitmap(case.seed, case.width, case.height).pixels()
            assertSameColour(case.first, pixels.first(), "${case.seed} first")
            assertSameColour(case.last, pixels.last(), "${case.seed} last")
        }
    }

    private fun assertSameColour(expected: Int, actual: Int, name: String) {
        listOf(24, 16, 8, 0).forEach { shift ->
            val difference = abs((expected ushr shift and 0xFF) - (actual ushr shift and 0xFF))
            assertTrue(difference <= MAX_CHANNEL_DIFFERENCE, "$name: channel at bit $shift is off by $difference")
        }
    }

    @Test
    fun zeroAndNegativeDimensionsAreRejected() {
        assertFailsWith<IllegalArgumentException> { BitmapGenerator.generateBitmap("bad", width = 0) }
        assertFailsWith<IllegalArgumentException> { BitmapGenerator.generateBitmap("bad", height = -1) }
        assertFailsWith<IllegalArgumentException> { BitmapGenerator.generateBitmap("bad", 10, Int.MIN_VALUE) }
        val message = assertFailsWith<IllegalArgumentException> {
            BitmapGenerator.generateBitmap("bad", width = 100, height = 0)
        }.message.orEmpty()
        assertTrue(message.contains("height"), message)
    }

    @Test
    fun hugeDimensionsPassValidationAndAreTheCallersToBound() {
        // Validation only rejects non-positive sizes; it does not allocate, so the spec for an
        // enormous size resolves without drawing anything.
        val spec = specFor("huge", width = Int.MAX_VALUE, height = Int.MAX_VALUE)
        assertEquals(Int.MAX_VALUE, spec.width)
        assertEquals(Int.MAX_VALUE, spec.height)
    }

    private companion object {
        const val MAX_CHANNEL_DIFFERENCE = 2
        const val MIN_SEEDED_SIZE = 16
        const val MAX_SEEDED_SIZE = 32
    }
}

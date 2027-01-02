package net.sigmabeta.sage.ui.pagestrip

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import net.sigmabeta.sage.pdf.DocumentRegionDecoder
import net.sigmabeta.sage.testing.setUpSkiko
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalCoroutinesApi::class)
class TileCacheTest {
    @BeforeTest
    fun setUp() = setUpSkiko()

    /** Counts its decodes, and holds each one until [release] completes. */
    private class GatedDecoder : DocumentRegionDecoder {
        val release = CompletableDeferred<Unit>()
        var decodes = 0
        var failure: Throwable? = null

        override val pageCount = 1
        override val pageAspectRatio = 1f
        override val imageSize = IntSize(TILE_SIZE, TILE_SIZE)

        /** Decodes at this sample size don't wait. */
        var readySample = 0

        override suspend fun decodeRegion(region: IntRect, sampleSize: Int): ImageBitmap {
            if (sampleSize == readySample) return ImageBitmap(1, 1)
            decodes++
            failure?.let { throw it }
            release.await()
            return ImageBitmap(1, 1)
        }

        override fun close() = Unit
    }

    private val tile = Tile(IntRect(0, 0, TILE_SIZE, TILE_SIZE), sampleSize = 1)

    @Test
    fun aTileWantedAgainWhileItsOldDecodeWindsDownIsDecodedOnce() = runTest {
        val decoder = GatedDecoder()
        val cache = TileCache(decoder)

        cache.request(listOf(tile), scope = this)
        runCurrent()
        // Unwanted, so its decode is cancelled; wanted again before that decode has wound down.
        cache.request(emptyList(), scope = this)
        cache.request(listOf(tile), scope = this)
        runCurrent()
        // Still wanted: the decode under way covers it.
        cache.request(listOf(tile), scope = this)
        runCurrent()

        assertEquals(2, decoder.decodes)
        decoder.release.complete(Unit)
    }

    @Test
    fun aTileAtAnotherSampleSizeStaysUntilItsReplacementIsDecoded() = runTest {
        val decoder = GatedDecoder().apply { readySample = 2 }
        val cache = TileCache(decoder)
        val coarse = tile.copy(sampleSize = 2)
        cache.request(listOf(coarse), scope = this)
        runCurrent()

        cache.request(listOf(tile), scope = this)
        runCurrent()
        assertEquals(setOf(coarse), cache.bitmaps.keys.toSet(), "the old tile covers until the new one is there")

        decoder.release.complete(Unit)
        runCurrent()
        assertEquals(setOf(tile), cache.bitmaps.keys.toSet())
    }

    @Test
    fun aTileThatWentOffScreenIsDropped() = runTest {
        val decoder = GatedDecoder().apply { readySample = 1 }
        val cache = TileCache(decoder)
        val elsewhere = Tile(IntRect(TILE_SIZE, 0, 2 * TILE_SIZE, TILE_SIZE), sampleSize = 1)
        cache.request(listOf(tile), scope = this)
        runCurrent()

        cache.request(listOf(elsewhere), scope = this)
        assertEquals(emptySet(), cache.bitmaps.keys.toSet())
        runCurrent()
    }

    @Test
    fun aTileWhoseDecodeThrowsAnErrorIsLeftOutAndNotTriedAgainWhileWanted() = runTest {
        val decoder = GatedDecoder().apply { failure = OutOfMemoryError("No room for the tile.") }
        val cache = TileCache(decoder)

        cache.request(listOf(tile), scope = this)
        runCurrent()
        cache.request(listOf(tile), scope = this)
        runCurrent()

        assertEquals(1, decoder.decodes)
        assertEquals(emptyMap(), cache.bitmaps.toMap())
    }
}

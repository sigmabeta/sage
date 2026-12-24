package net.sigmabeta.sage.ui.pagestrip

import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.registerSkikoComposeImplementation
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import net.sigmabeta.sage.pdf.DocumentRegionDecoder
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalCoroutinesApi::class)
class TileCacheTest {
    /** Compose does this itself once it shows a window; a test that draws without one has to. */
    @OptIn(InternalComposeUiApi::class)
    @BeforeTest
    fun registerSkiko() = registerSkikoComposeImplementation()

    /** Counts its decodes, and holds each one until [release] completes. */
    private class GatedDecoder : DocumentRegionDecoder {
        val release = CompletableDeferred<Unit>()
        var decodes = 0

        override val pageCount = 1
        override val pageAspectRatio = 1f
        override val imageSize = IntSize(TILE_SIZE, TILE_SIZE)

        override suspend fun decodeRegion(region: IntRect, sampleSize: Int): ImageBitmap {
            decodes++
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
}

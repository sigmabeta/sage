package net.sigmabeta.sage.ui.pagestrip

import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.graphics.ImageBitmap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.launch
import net.sigmabeta.sage.pdf.DocumentRegionDecoder

/**
 * The decoded tiles of one document, keyed by region and sample size.
 *
 * [request] keeps exactly the tiles asked for. It starts decodes for missing ones in the scope it is
 * given, so cancelling that scope stops them all; the decoder works off the main thread. It cancels
 * decodes of tiles no longer wanted, and drops bitmaps that went off screen or are at a stale sample
 * size. A tile whose decode failed is not retried while it stays wanted.
 */
internal class TileCache(private val decoder: DocumentRegionDecoder) {
    /** Decoded tiles, observable so drawing follows decodes. */
    val bitmaps = mutableStateMapOf<Tile, ImageBitmap>()

    private val decoding = mutableMapOf<Tile, Job>()

    private val failed = mutableSetOf<Tile>()

    fun request(wanted: List<Tile>, scope: CoroutineScope) {
        val wantedSet = wanted.toSet()
        decoding.keys.filter { it !in wantedSet }.forEach { decoding.remove(it)?.cancel() }
        bitmaps.keys.filter { it !in wantedSet }.forEach { bitmaps.remove(it) }
        failed.retainAll(wantedSet)
        wanted
            .filter { it !in bitmaps && it !in decoding && it !in failed }
            .forEach { tile -> decoding[tile] = scope.launch { decode(tile) } }
    }

    // A region that fails to decode, with an Error too, must not take the viewer down: the base layer stays in
    // its place.
    @Suppress("TooGenericExceptionCaught", "SwallowedException")
    private suspend fun decode(tile: Tile) {
        try {
            bitmaps[tile] = decoder.decodeRegion(tile.region, tile.sampleSize)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Throwable) {
            failed += tile
        } finally {
            // A cancelled decode can finish after a newer one for the same tile started: leave that one.
            val self = currentCoroutineContext()[Job]
            if (decoding[tile] === self) decoding.remove(tile)
        }
    }
}

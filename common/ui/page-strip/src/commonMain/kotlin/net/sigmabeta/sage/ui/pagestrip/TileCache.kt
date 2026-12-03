package net.sigmabeta.sage.ui.pagestrip

import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.graphics.ImageBitmap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import net.sigmabeta.sage.pdf.DocumentRegionDecoder

/**
 * The decoded tiles of one document, keyed by region and sample size.
 *
 * [request] keeps exactly the tiles asked for: it starts decodes for missing ones in [scope] (the
 * decoder works off the main thread), cancels decodes of tiles no longer wanted, and drops bitmaps
 * that went off screen or are at a stale sample size. A tile whose decode failed is not retried
 * while it stays wanted.
 */
internal class TileCache(
    private val decoder: DocumentRegionDecoder,
    private val scope: CoroutineScope,
) {
    /** Decoded tiles, observable so drawing follows decodes. */
    val bitmaps = mutableStateMapOf<Tile, ImageBitmap>()

    private val decoding = mutableMapOf<Tile, Job>()

    private val failed = mutableSetOf<Tile>()

    fun request(wanted: List<Tile>) {
        val wantedSet = wanted.toSet()
        decoding.keys.filter { it !in wantedSet }.forEach { decoding.remove(it)?.cancel() }
        bitmaps.keys.filter { it !in wantedSet }.forEach { bitmaps.remove(it) }
        failed.retainAll(wantedSet)
        wanted
            .filter { it !in bitmaps && it !in decoding && it !in failed }
            .forEach { tile -> decoding[tile] = scope.launch { decode(tile) } }
    }

    // A region that fails to decode must not take the viewer down: the base layer stays in its place.
    @Suppress("TooGenericExceptionCaught", "SwallowedException")
    private suspend fun decode(tile: Tile) {
        try {
            bitmaps[tile] = decoder.decodeRegion(tile.region, tile.sampleSize)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            failed += tile
        } finally {
            decoding.remove(tile)
        }
    }
}

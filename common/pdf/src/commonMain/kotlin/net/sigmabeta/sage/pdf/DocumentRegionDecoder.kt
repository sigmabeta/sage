package net.sigmabeta.sage.pdf

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize

/**
 * Every Page of one document (a PDF, or a [PdfPageRange] of one) laid side by side, with no gaps, as a
 * single virtual image that can be decoded one region at a time. A zoomable viewer asks for the tiles
 * it needs and never holds the whole strip.
 *
 * All Pages share the size of the first one, so [imageSize] is `pageCount * pageWidth` by `pageHeight`.
 * The virtual image is measured in pixels at the factory's scale (PDF points times the scale).
 *
 * Open one through [DocumentRegionDecoderFactory]. Implementations serialise their own decoding, so
 * [decodeRegion] is safe to call from several coroutines, and they decode off the caller's thread.
 *
 * [close] never blocks, so it is safe on the main thread. A decode in flight finishes, and the document
 * is closed as it ends. A [decodeRegion] called after [close] throws
 * [kotlinx.coroutines.CancellationException].
 *
 * Known risk: nothing here depends on a third-party viewer's internals. The Android implementation
 * drives `android.graphics.pdf.PdfRenderer`, which cannot run on a host JVM, so only the desktop
 * implementation is covered by host tests. The Android path is covered by a device gate.
 */
interface DocumentRegionDecoder : AutoCloseable {
    val pageCount: Int

    /** Width divided by height of one Page. */
    val pageAspectRatio: Float

    /** The whole strip, in virtual-image pixels. */
    val imageSize: IntSize

    /**
     * The decoder that reads the document itself: this one, or what it wraps. Two wrappers of one decoder,
     * such as the same document on two colours of paper, have the same one. [findMargins] looks at its Pages.
     *
     * A wrapper that is a `DocumentRegionDecoder by inner` has this right already. One that changes where
     * on a Page things are must return itself.
     */
    val original: DocumentRegionDecoder get() = this

    /**
     * Decodes [region] (virtual-image pixels, at sample size 1) shrunk by [sampleSize] (1, 2, 4, ...).
     * The result is `region.size / sampleSize` pixels, at least 1 x 1.
     *
     * Parts of [region] that lie outside [imageSize], and any part of a Page the PDF leaves unpainted,
     * come back **transparent**, so a caller that wants a white sheet draws its own backdrop.
     */
    suspend fun decodeRegion(region: IntRect, sampleSize: Int): ImageBitmap
}

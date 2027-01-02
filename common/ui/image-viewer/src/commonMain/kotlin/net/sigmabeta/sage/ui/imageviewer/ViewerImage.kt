package net.sigmabeta.sage.ui.imageviewer

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import coil3.Image
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.compose.LocalPlatformContext
import coil3.compose.asPainter
import coil3.memory.MemoryCache
import coil3.request.CachePolicy
import coil3.request.ErrorResult
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.maxBitmapSize
import coil3.size.Size as CoilSize
import kotlinx.coroutines.yield
import net.sigmabeta.sage.images.SourceInfo
import net.sigmabeta.sage.ui.composables.subs.platformImageModel
import kotlin.math.abs
import kotlin.math.roundToInt

/** How far an item's image has got. */
internal sealed interface ViewerImage {
    /** Still loading. [standIn] is a smaller copy that another screen has drawn, if the loader has it. */
    class Loading(val standIn: DrawnImage?) : ViewerImage

    class Loaded(val image: DrawnImage) : ViewerImage

    data object Failed : ViewerImage
}

/** An image as painters, one per band. [width] and [height] are its own pixels, or 0 if it has none. */
internal class DrawnImage(val width: Int, val height: Int, val bands: List<DrawnBand>)

/** Both painters draw the same pixels: [smooth] blends them when they are enlarged, [sharp] keeps them squares. */
internal class DrawnBand(val band: ImageBand, val smooth: Painter, val sharp: Painter)

/**
 * Loads [source] at its original size while composed, and again for each new [attempt]. The image is held
 * here alone: it isn't put in the loader's memory cache, where a few originals would push out every
 * thumbnail, so it goes when its item leaves composition.
 */
@Composable
internal fun rememberViewerImage(source: SourceInfo, attempt: Int): ViewerImage {
    val context = LocalPlatformContext.current
    var image by remember(context, source, attempt) {
        mutableStateOf<ViewerImage>(ViewerImage.Loading(cachedImage(context, source)))
    }
    LaunchedEffect(context, source, attempt) { image = loadImage(context, source) }
    return image
}

private suspend fun loadImage(context: PlatformContext, source: SourceInfo): ViewerImage {
    val request = ImageRequest.Builder(context)
        .data(platformImageModel(source.info))
        .size(CoilSize.ORIGINAL)
        // Coil otherwise shrinks an image to 4096 px a side, which a long one passes.
        .maxBitmapSize(CoilSize.ORIGINAL)
        .memoryCachePolicy(CachePolicy.READ_ONLY)
        .readablePixels()
        .build()
    return when (val result = SingletonImageLoader.get(context).execute(request)) {
        is SuccessResult -> ViewerImage.Loaded(cutIntoBands(result.image, context))
        is ErrorResult -> ViewerImage.Failed
    }
}

/** What the loader's memory cache has under [source]'s own address, as a `CrossfadeImage` looks it up. */
private fun cachedImage(context: PlatformContext, source: SourceInfo): DrawnImage? {
    val url = source.info as? String ?: return null
    val cached = SingletonImageLoader.get(context).memoryCache?.get(MemoryCache.Key(url))
    return cached?.let { wholeImage(it.image, context) }
}

private fun wholeImage(image: Image, context: PlatformContext): DrawnImage {
    val height = image.height.coerceAtLeast(0)
    val band = DrawnBand(
        band = ImageBand(0, maxOf(1, height)),
        smooth = image.asPainter(context, FilterQuality.Medium),
        sharp = image.asPainter(context, FilterQuality.None),
    )
    return DrawnImage(image.width.coerceAtLeast(0), height, listOf(band))
}

/** Copies a long [image] into bitmaps of one band each, so that no texture is longer than that. */
private suspend fun cutIntoBands(image: Image, context: PlatformContext): DrawnImage {
    if (image.height <= MAX_BAND_HEIGHT) return wholeImage(image, context)
    val painter = image.asPainter(context, FilterQuality.None)
    val whole = Size(image.width.toFloat(), image.height.toFloat())
    val bands = bandsOf(image.height).map { band ->
        // On the UI thread, where a browser has no other, but not all in one frame.
        yield()
        val bitmap = ImageBitmap(image.width, band.height)
        val size = Size(whole.width, band.height.toFloat())
        CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(bitmap), size) {
            translate(top = -band.top.toFloat()) { with(painter) { draw(whole) } }
        }
        DrawnBand(
            band = band,
            smooth = BitmapPainter(bitmap, filterQuality = FilterQuality.Medium),
            sharp = BitmapPainter(bitmap, filterQuality = FilterQuality.None),
        )
    }
    return DrawnImage(image.width, image.height, bands)
}

/**
 * Draws [image] over [size] from [topLeft], on whole pixels, leaving out the bands off the display. Its enlarged
 * pixels are blended, or squares when [isSharp].
 */
internal fun DrawScope.drawViewerImage(image: DrawnImage, topLeft: Offset, size: Size, isSharp: Boolean = false) {
    val width = pixelsFor(size.width, image.width)
    val height = pixelsFor(size.height, image.height)
    val left = topLeft.x.roundToInt().toFloat()
    val top = topLeft.y.roundToInt()
    image.bands.forEach { band ->
        val painter = if (isSharp) band.sharp else band.smooth
        val rows = band.band.placeIn(maxOf(1, image.height), drawnTop = top, drawnHeight = height)
        if (isOnDisplay(rows, this.size.height.roundToInt())) {
            val bandSize = Size(width.toFloat(), (rows.last - rows.first + 1).toFloat())
            translate(left, rows.first.toFloat()) { with(painter) { draw(bandSize) } }
        }
    }
}

/**
 * The pixels to draw [wanted] over. An image made at the display's density can differ from its size in dp by a
 * rounding; drawn over its own pixels then, it stays exactly as sharp as it is.
 */
private fun pixelsFor(wanted: Float, own: Int): Int {
    val pixels = wanted.roundToInt()
    return if (abs(pixels - own) <= 1) own else pixels
}

/** Asks for a bitmap that can be drawn into another, which Android's hardware bitmaps can't. */
internal expect fun ImageRequest.Builder.readablePixels(): ImageRequest.Builder

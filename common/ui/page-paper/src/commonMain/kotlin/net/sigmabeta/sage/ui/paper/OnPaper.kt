package net.sigmabeta.sage.ui.paper

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * An image of one whole Page, such as a thumbnail, laid on [paper] in its colours: what
 * [PagePaperDecoder] does for a document's tiles. Runs on [dispatcher]. On Android the image must not be
 * a hardware bitmap, whose pixels can't be read.
 */
suspend fun ImageBitmap.onPaper(
    paper: PagePaper,
    dispatcher: CoroutineDispatcher = Dispatchers.Default,
): ImageBitmap = withContext(dispatcher) {
    val argb = argbPixels()
    val scan = ScannedPaper.of(argb, width)
    if (scan == null) {
        inkOnPaper(this@onPaper, paper)
    } else {
        scan.recolour(argb, width, PageArea.Whole, paper)
        imageBitmapOf(argb, width, height)
    }
}

/** Straight ARGB pixels of the [columns] columns from [left]. */
internal fun ImageBitmap.argbPixels(left: Int = 0, columns: Int = width): IntArray =
    IntArray(columns * height).also { readPixels(it, startX = left, width = columns, height = height) }

/** [ink] through the paper's colour filter, over the paper: all a Page needs that brings no paper of its own. */
internal fun inkOnPaper(ink: ImageBitmap, paper: PagePaper): ImageBitmap {
    val sheet = ImageBitmap(ink.width, ink.height)
    Canvas(sheet).apply {
        drawRect(
            Rect(0f, 0f, ink.width.toFloat(), ink.height.toFloat()),
            Paint().apply { color = paper.paperColor },
        )
        drawImageRect(
            image = ink,
            dstOffset = IntOffset.Zero,
            dstSize = IntSize(ink.width, ink.height),
            paint = Paint().apply { colorFilter = paper.contentColorFilter },
        )
    }
    return sheet
}

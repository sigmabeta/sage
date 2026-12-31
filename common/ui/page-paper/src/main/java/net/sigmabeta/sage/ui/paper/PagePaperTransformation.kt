package net.sigmabeta.sage.ui.paper

import androidx.compose.ui.graphics.ImageBitmap
import coil3.Bitmap
import coil3.size.Size
import coil3.transform.Transformation

/**
 * Lays an image of one whole Page on [paper], as [onPaper] does, while Coil loads it: add it to the
 * request for a thumbnail or a page image. Coil runs it once, off the main thread, and caches the
 * result apart from the other papers'.
 */
class PagePaperTransformation(private val paper: PagePaper) : Transformation() {
    override val cacheKey = "page-paper-${paper.name}"

    override suspend fun transform(input: Bitmap, size: Size): Bitmap =
        input.asPageImage().onPaper(paper).asCoilBitmap()
}

internal expect fun Bitmap.asPageImage(): ImageBitmap

internal expect fun ImageBitmap.asCoilBitmap(): Bitmap

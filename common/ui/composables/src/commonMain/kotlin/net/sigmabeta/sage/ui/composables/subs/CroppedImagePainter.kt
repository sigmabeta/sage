package net.sigmabeta.sage.ui.composables.subs

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.painter.Painter
import net.sigmabeta.sage.components.ImageCrop

/** Wraps [wrapped] so only [crop] shows; null leaves the painter as it is. */
internal fun Painter.withCrop(crop: ImageCrop?): Painter =
    if (crop == null) this else CroppedImagePainter(this, crop)

/**
 * Shows only [crop] of [wrapped] at the wrapped painter's own proportions for that part, so a scale
 * that covers the frame still fills it.
 */
private class CroppedImagePainter(
    private val wrapped: Painter,
    private val crop: ImageCrop,
) : Painter() {
    override val intrinsicSize: Size
        get() {
            val size = wrapped.intrinsicSize
            return if (size.isSpecified) {
                Size(size.width * crop.width, size.height * crop.height)
            } else {
                Size.Unspecified
            }
        }

    override fun DrawScope.onDraw() {
        if (!wrapped.intrinsicSize.isSpecified) {
            with(wrapped) { draw(size) }
            return
        }
        val fullWidth = size.width / crop.width
        val fullHeight = size.height / crop.height
        clipRect {
            translate(left = -crop.left * fullWidth, top = -crop.top * fullHeight) {
                with(wrapped) { draw(Size(fullWidth, fullHeight)) }
            }
        }
    }
}

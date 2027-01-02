package net.sigmabeta.sage.ui.composables.subs

import coil3.size.Dimension
import coil3.size.Size as CoilSize
import net.sigmabeta.sage.components.GridImageSize
import net.sigmabeta.sage.components.ImageCrop

/** How large a bitmap to request for a measured frame, after any crop is accounted for. */
internal sealed interface ImageSizeRequest {
    /** The smallest [GridImageSize] bucket that covers the request. */
    data class Bucket(val bucket: GridImageSize) : ImageSizeRequest

    /** A crop needs more than every bucket, so the original is loaded. */
    data object Original : ImageSizeRequest
}

/**
 * The bucket a frame of [measured] pixels needs. A [crop] shows only part of the picture, so each
 * bounded frame axis is divided by the crop's fraction on that axis before the larger is bucketed;
 * a cropped request past the largest bucket loads the original. Without a crop the largest bucket
 * is used, as before. `null` when neither axis is bounded (or both are zero) so Coil's own
 * fallback resolves the request.
 */
internal fun imageSizeRequest(measured: CoilSize, crop: ImageCrop?): ImageSizeRequest? {
    val width = (measured.width as? Dimension.Pixels)?.px?.toFloat() ?: 0f
    val height = (measured.height as? Dimension.Pixels)?.px?.toFloat() ?: 0f
    val required = maxOf(width / (crop?.width ?: 1f), height / (crop?.height ?: 1f))
    if (required <= 0f) return null
    val bucket = GridImageSize.entries.firstOrNull { required <= it.pixels }
    return when {
        bucket != null -> ImageSizeRequest.Bucket(bucket)
        crop == null -> ImageSizeRequest.Bucket(GridImageSize.entries.last())
        else -> ImageSizeRequest.Original
    }
}

/**
 * The Coil size for [measured] and [crop]: a square bucket (the largest without a crop), the
 * original for a crop past the largest bucket, or the measurement when unbounded.
 */
internal fun bucketedRequestSize(measured: CoilSize, crop: ImageCrop?): CoilSize =
    when (val request = imageSizeRequest(measured, crop)) {
        is ImageSizeRequest.Bucket -> CoilSize(request.bucket.pixels, request.bucket.pixels)
        ImageSizeRequest.Original -> CoilSize.ORIGINAL
        null -> measured
    }

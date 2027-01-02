package net.sigmabeta.sage.ui.imageviewer

import coil3.request.ImageRequest

internal actual fun ImageRequest.Builder.readablePixels(): ImageRequest.Builder = this

/** A browser app listens for Escape on `window`, which hears it whether or not the viewer took it. */
internal actual val closesOnEscape = false

internal actual val wheelNotch = WHEEL_NOTCH_PX

private const val WHEEL_NOTCH_PX = 100f

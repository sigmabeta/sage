package net.sigmabeta.sage.ui.imageviewer

import coil3.request.ImageRequest
import coil3.request.allowHardware

internal actual fun ImageRequest.Builder.readablePixels(): ImageRequest.Builder = allowHardware(false)

internal actual val closesOnEscape = true

internal actual val wheelNotch = 1f

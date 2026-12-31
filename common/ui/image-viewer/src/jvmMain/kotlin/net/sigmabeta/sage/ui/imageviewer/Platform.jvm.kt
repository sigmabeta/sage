package net.sigmabeta.sage.ui.imageviewer

import coil3.request.ImageRequest

internal actual fun ImageRequest.Builder.readablePixels(): ImageRequest.Builder = this

internal actual val closesOnEscape = true

internal actual fun prefersReducedMotion(): Boolean = false

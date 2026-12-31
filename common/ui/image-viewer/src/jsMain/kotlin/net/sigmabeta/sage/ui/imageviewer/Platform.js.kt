package net.sigmabeta.sage.ui.imageviewer

import coil3.request.ImageRequest
import net.sigmabeta.sage.webshell.prefersReducedMotion as browserPrefersReducedMotion

internal actual fun ImageRequest.Builder.readablePixels(): ImageRequest.Builder = this

/** A browser app listens for Escape on `window`, which hears it whether or not the viewer took it. */
internal actual val closesOnEscape = false

internal actual fun prefersReducedMotion(): Boolean = browserPrefersReducedMotion()

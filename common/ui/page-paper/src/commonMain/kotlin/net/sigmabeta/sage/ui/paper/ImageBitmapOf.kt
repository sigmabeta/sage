package net.sigmabeta.sage.ui.paper

import androidx.compose.ui.graphics.ImageBitmap

/** An image of [width] x [height] opaque ARGB pixels. */
internal expect fun imageBitmapOf(argb: IntArray, width: Int, height: Int): ImageBitmap

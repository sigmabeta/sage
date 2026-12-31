package net.sigmabeta.sage.ui.paper

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asComposeImageBitmap
import androidx.compose.ui.graphics.asSkiaBitmap
import org.jetbrains.skia.Bitmap

internal actual fun Bitmap.asPageImage(): ImageBitmap = asComposeImageBitmap()

internal actual fun ImageBitmap.asCoilBitmap(): Bitmap = asSkiaBitmap()

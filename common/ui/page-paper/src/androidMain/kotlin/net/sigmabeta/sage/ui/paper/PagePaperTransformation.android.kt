package net.sigmabeta.sage.ui.paper

import android.graphics.Bitmap
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap

internal actual fun Bitmap.asPageImage(): ImageBitmap = asImageBitmap()

internal actual fun ImageBitmap.asCoilBitmap(): Bitmap = asAndroidBitmap()

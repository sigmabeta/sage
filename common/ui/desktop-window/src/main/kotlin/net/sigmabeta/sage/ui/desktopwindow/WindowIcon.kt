package net.sigmabeta.sage.ui.desktopwindow

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.toComposeImageBitmap
import org.jetbrains.skia.Image
import java.io.InputStream

/**
 * The image at [resource] on the classpath, for `Window(icon = ...)`: a path without a leading slash, such as
 * `icons/myapp.png`. Takes any bitmap format Skia reads, PNG and WebP among them, but not SVG.
 *
 * `null` when there is no such resource or it isn't an image, which leaves the window the platform's default icon.
 */
@Composable
fun rememberWindowIcon(resource: String): Painter? = remember(resource) { loadWindowIcon(resource) }

internal fun loadWindowIcon(resource: String): Painter? = openResource(resource)?.let { stream ->
    runCatching {
        BitmapPainter(Image.makeFromEncoded(stream.use { it.readBytes() }).toComposeImageBitmap())
    }.getOrNull()
}

private fun openResource(resource: String): InputStream? =
    Thread.currentThread().contextClassLoader?.getResourceAsStream(resource)
        ?: ClassLoader.getSystemResourceAsStream(resource)

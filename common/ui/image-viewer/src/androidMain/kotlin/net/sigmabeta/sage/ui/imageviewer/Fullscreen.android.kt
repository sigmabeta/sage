package net.sigmabeta.sage.ui.imageviewer

import android.view.Window
import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import net.sigmabeta.sage.webshell.FullscreenHost
import net.sigmabeta.sage.webshell.FullscreenSession
import java.lang.ref.WeakReference
import java.util.WeakHashMap

/** Only used on the main thread. Neither keys nor values keep a closed Activity's window. */
private val windowFullscreens = WeakHashMap<Window, Fullscreen>()

@Composable
actual fun rememberFullscreen(): Fullscreen {
    val window = LocalActivity.current?.window
    return remember(window) {
        if (window == null) {
            Fullscreen(FullscreenSession(WindowFullscreen(null)))
        } else {
            windowFullscreens.getOrPut(window) { Fullscreen(FullscreenSession(WindowFullscreen(window))) }
        }
    }
}

/**
 * Hides the system's bars of a window. Android always allows it, and a swipe from the edge only peeks at
 * the bars, so it never reports that the reader left.
 */
private class WindowFullscreen(window: Window?) : FullscreenHost {
    private val window = WeakReference(window)
    private var onChange: (Boolean) -> Unit = {}

    override val isSupported: Boolean get() = window.get() != null
    override val allowsRequest = true
    override val isPageVisible = true

    override fun request(onRefused: () -> Unit) {
        val controller = controller()
        if (controller == null) {
            onRefused()
        } else {
            // API 30 and below otherwise spend the reader's first touch on showing the bars again. From API 31
            // this is the default.
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
            onChange(true)
        }
    }

    override fun exit() {
        controller()?.show(WindowInsetsCompat.Type.systemBars())
        onChange(false)
    }

    override fun onChange(listener: (isFullscreen: Boolean) -> Unit) {
        onChange = listener
    }

    private fun controller() = window.get()?.let { WindowCompat.getInsetsController(it, it.decorView) }
}

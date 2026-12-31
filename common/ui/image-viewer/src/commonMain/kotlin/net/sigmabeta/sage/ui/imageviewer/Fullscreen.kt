package net.sigmabeta.sage.ui.imageviewer

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import net.sigmabeta.sage.webshell.FullscreenSession

/**
 * Shows the app over the whole display: the page in a browser, and the window without the system's bars on
 * Android. On the desktop it does nothing.
 *
 * A browser goes fullscreen only inside the reader's touch, and never for a mouse or a key; see [request]. An
 * [ImageViewer] uses it by itself. A screen that opens one from a touch calls [request] in that click handler,
 * so that the viewer is fullscreen from the start.
 */
@Stable
class Fullscreen internal constructor(private val session: FullscreenSession) {
    /** Whether the app is fullscreen because it asked to be. */
    var isActive: Boolean by mutableStateOf(session.isActive)
        private set

    init {
        session.onActiveChanged { isActive = it }
    }

    /**
     * Asks to go fullscreen. Call it straight from a click handler, not from a coroutine or an effect that
     * follows. It does nothing when the last input wasn't a touch, or when the browser can't or won't.
     */
    fun request() = session.request()

    /** Goes back to the window. An [ImageViewer] does it by itself when it closes. */
    fun exit() = session.exit()

    /** Keeps fullscreen until the returned function is called; see [FullscreenSession.hold]. */
    internal fun hold(onLeft: () -> Unit): () -> Unit = session.hold(onLeft)
}

/**
 * The [Fullscreen] of this page or window: the same one on every screen. In a browser, a screen that calls
 * [Fullscreen.request] must have composed this before the touch.
 */
@Composable
expect fun rememberFullscreen(): Fullscreen

package net.sigmabeta.sage.ui.desktopwindow

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.platform.LocalWindowInfo
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Whether one desktop window has OS focus, as a [StateFlow] that exists before the window does.
 *
 * Create it at app start, with the dependency graph, so a service that should only work while the
 * user is looking (a poller, a refresher) can observe [focused] without depending on Compose or AWT.
 * The window feeds it with [TrackWindowFocus]; until then, and after the window leaves composition,
 * it reports unfocused. Use one holder per window.
 */
class WindowFocus {
    private val state = MutableStateFlow(false)

    /** `true` while the window has focus. Starts `false`. */
    val focused: StateFlow<Boolean> = state.asStateFlow()

    /** Sets the focus by hand; [TrackWindowFocus] calls this for a real window. Any thread. */
    fun setFocused(focused: Boolean) {
        state.value = focused
    }

    /**
     * Feeds this holder from the enclosing window's `LocalWindowInfo.isWindowFocused`. Call inside
     * the window's content. Leaving composition reports unfocused.
     */
    @Composable
    fun TrackWindowFocus() {
        val isWindowFocused = LocalWindowInfo.current.isWindowFocused

        SideEffect { setFocused(isWindowFocused) }

        DisposableEffect(this) {
            onDispose { setFocused(false) }
        }
    }
}

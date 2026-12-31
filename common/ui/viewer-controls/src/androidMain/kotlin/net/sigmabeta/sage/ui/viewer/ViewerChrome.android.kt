package net.sigmabeta.sage.ui.viewer

import android.view.Window
import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import java.util.WeakHashMap

/**
 * The viewers hiding the bars of each window. Only used on the main thread. The keys are weak and the
 * values know nothing of their window, so a closed Activity's window isn't kept.
 */
private val hideRequests = WeakHashMap<Window, HideRequests>()

@Composable
internal actual fun HideSystemBars() {
    val window = LocalActivity.current?.window ?: return
    DisposableEffect(window) {
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        // API 30 and below otherwise spend the reader's first touch on showing the bars again, so a
        // swipe meant for the strip would do nothing. From API 31 this is the default.
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        val requests = hideRequests.getOrPut(window) { HideRequests() }
        requests.add()
        controller.hide(WindowInsetsCompat.Type.systemBars())
        onDispose {
            if (requests.remove()) controller.show(WindowInsetsCompat.Type.systemBars())
        }
    }
}

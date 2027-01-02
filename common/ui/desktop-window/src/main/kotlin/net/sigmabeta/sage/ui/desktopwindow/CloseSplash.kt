package net.sigmabeta.sage.ui.desktopwindow

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import java.awt.GraphicsEnvironment
import java.awt.SplashScreen

/**
 * Closes the splash image Java has shown since the process started (`-splash:`, which `sageDesktopApp.splashImage`
 * sets) once the window's content first composes. Call it inside `Window { }`.
 *
 * Does nothing without a splash or a display, and calling it again is safe.
 */
@Composable
fun CloseSplash() {
    CloseSplash(JavaSplash)
}

@Composable
internal fun CloseSplash(platform: SplashPlatform) {
    LaunchedEffect(platform) { closeSplash(platform) }
}

/** Java's splash, split out so that closing it can be tested without a display. */
internal interface SplashPlatform {
    /** Without a display there is no splash, and asking for one throws. */
    val isHeadless: Boolean

    /** The splash on the screen, or `null` when there is none (any more). */
    fun find(): OpenSplash?
}

internal fun interface OpenSplash {
    fun close()
}

private object JavaSplash : SplashPlatform {
    override val isHeadless: Boolean get() = GraphicsEnvironment.isHeadless()

    override fun find(): OpenSplash? = SplashScreen.getSplashScreen()?.let { OpenSplash(it::close) }
}

internal fun closeSplash(platform: SplashPlatform) {
    if (platform.isHeadless) return
    try {
        platform.find()?.close()
    } catch (_: IllegalStateException) {
        // Java closed it first, as it does when it shows a window.
    } catch (_: UnsupportedOperationException) {
        // This desktop has no splash screens.
    }
}

package net.sigmabeta.sage.ui.imageviewer

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import net.sigmabeta.sage.webshell.FullscreenHost
import net.sigmabeta.sage.webshell.FullscreenSession

@Composable
actual fun rememberFullscreen(): Fullscreen = remember { Fullscreen(FullscreenSession(NoFullscreen)) }

/** A desktop app stays in its window. */
private object NoFullscreen : FullscreenHost {
    override val isSupported = false
    override val allowsRequest = false
    override val isPageVisible = true

    override fun request(onRefused: () -> Unit) = onRefused()

    override fun exit() = Unit

    override fun onChange(listener: (isFullscreen: Boolean) -> Unit) = Unit
}

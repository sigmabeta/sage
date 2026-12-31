package net.sigmabeta.sage.ui.viewer

import androidx.compose.runtime.Composable
import net.sigmabeta.sage.ui.navscaffold.ShellChrome
import net.sigmabeta.sage.ui.tabshell.RequestShellChrome

/**
 * Hides the shell's top bar and navigation bar, and on Android the system's bars, unless [visible].
 * Call it from the viewer's screen inside `SageTabShell`, with [UiChromeVisibility.visible]; the bars
 * of every other screen stay.
 */
@Composable
fun ViewerChrome(visible: Boolean) {
    if (visible) return
    RequestShellChrome(ShellChrome(showTopBar = false, showNavBar = false))
    HideSystemBars()
}

/** Hides the platform's own bars while composed, where there are any; a swipe from the edge peeks at them. */
@Composable
internal expect fun HideSystemBars()

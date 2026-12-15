package net.sigmabeta.sage.ui.tabshell

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.staticCompositionLocalOf
import net.sigmabeta.sage.components.TitleBarModel
import net.sigmabeta.sage.ui.navscaffold.ShellChrome

/**
 * Chrome and title requests keyed by the screen that made them.
 *
 * A screen's request only applies while that screen is the shell's active top screen (see
 * [effectiveShellChrome] and [effectiveShellTitle]). Moving to another route therefore resets the
 * chrome to the shell's default without an effect-ordering race, and the outgoing screen's request
 * stops applying the moment the route changes. Requests are registered and removed by
 * [RequestShellChrome] and [ReportShellTitle] as their screen enters and leaves composition.
 */
@Stable
class ShellChromeController {
    private val chromeRequests = mutableStateMapOf<String, ShellChrome>()
    private val titleReports = mutableStateMapOf<String, TitleBarModel>()

    internal fun requestChrome(screenKey: String, chrome: ShellChrome) {
        chromeRequests[screenKey] = chrome
    }

    internal fun removeChrome(screenKey: String) {
        chromeRequests.remove(screenKey)
    }

    internal fun reportTitle(screenKey: String, model: TitleBarModel) {
        titleReports[screenKey] = model
    }

    internal fun removeTitle(screenKey: String) {
        titleReports.remove(screenKey)
    }

    internal fun chromeFor(activeScreenKey: String?, defaultChrome: ShellChrome): ShellChrome =
        effectiveShellChrome(chromeRequests, activeScreenKey, defaultChrome)

    internal fun titleFor(activeScreenKey: String?): TitleBarModel? =
        effectiveShellTitle(titleReports, activeScreenKey)
}

/** Provided by [SageTabShell] around every screen and the shell chrome. */
val LocalShellChrome = staticCompositionLocalOf<ShellChromeController> {
    error("No ShellChromeController provided — render screens inside SageTabShell.")
}

/**
 * The key of the screen currently being composed inside a tab's stack. [SageTabShell] provides it
 * per screen inside the tab's `SlideTransition`, so every chrome and title request is attributed
 * to the screen that made it.
 */
internal val LocalShellScreenKey = staticCompositionLocalOf<String> {
    error("No screen key provided — call RequestShellChrome and ReportShellTitle from a screen.")
}

/**
 * Requests [chrome] for the screen that calls this, while that screen is the active route's top
 * screen. The request is registered when the call enters composition and removed when the screen
 * leaves it, so a screen never has to restore the default itself.
 */
@Composable
fun RequestShellChrome(chrome: ShellChrome) {
    val controller = LocalShellChrome.current
    val screenKey = LocalShellScreenKey.current
    DisposableEffect(controller, screenKey, chrome) {
        controller.requestChrome(screenKey, chrome)
        onDispose { controller.removeChrome(screenKey) }
    }
}

/**
 * Reports [model] as the title state of the screen that calls this, while that screen is the
 * active route's top screen. Without a report the shell falls back to the current tab's label.
 */
@Composable
fun ReportShellTitle(model: TitleBarModel) {
    val controller = LocalShellChrome.current
    val screenKey = LocalShellScreenKey.current
    DisposableEffect(controller, screenKey, model) {
        controller.reportTitle(screenKey, model)
        onDispose { controller.removeTitle(screenKey) }
    }
}

/**
 * The chrome the shell renders: the active top screen's request, or [defaultChrome] when that
 * screen has not requested anything.
 */
internal fun effectiveShellChrome(
    requests: Map<String, ShellChrome>,
    activeScreenKey: String?,
    defaultChrome: ShellChrome,
): ShellChrome = activeScreenKey?.let(requests::get) ?: defaultChrome

/** The title model the shell renders: the active top screen's report, or null when it has none. */
internal fun effectiveShellTitle(
    reports: Map<String, TitleBarModel>,
    activeScreenKey: String?,
): TitleBarModel? = activeScreenKey?.let(reports::get)

package net.sigmabeta.sage.ui.tabshell

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.staticCompositionLocalOf
import cafe.adriel.voyager.core.screen.Screen
import net.sigmabeta.sage.components.TitleBarModel
import net.sigmabeta.sage.ui.navscaffold.ShellChrome

/**
 * Chrome and title requests keyed by the tab and screen that made them (the route key
 * `"<tab key>/<screen key>"`, see [shellRouteKey]), so the same screen key in two tabs files two
 * separate requests.
 *
 * A screen's request only applies while that screen is the shell's active top screen (see
 * [effectiveShellChrome] and [effectiveShellTitle]). Moving to another route therefore resets the
 * chrome to the shell's default without an effect-ordering race, and the outgoing screen's request
 * stops applying the moment the route changes. Requests are registered and removed by
 * [RequestShellChrome] and [ReportShellTitle] as their screen enters and leaves composition.
 */
@Stable
internal class ShellChromeController {
    private val chromeRequests = mutableStateMapOf<String, ShellChrome>()
    private val titleReports = mutableStateMapOf<String, TitleBarModel>()

    fun requestChrome(requestKey: String, chrome: ShellChrome) {
        chromeRequests[requestKey] = chrome
    }

    fun removeChrome(requestKey: String) {
        chromeRequests.remove(requestKey)
    }

    fun reportTitle(requestKey: String, model: TitleBarModel) {
        titleReports[requestKey] = model
    }

    fun removeTitle(requestKey: String) {
        titleReports.remove(requestKey)
    }

    /** The chrome for the active screen filed under [requestKey]; see [effectiveShellChrome]. */
    fun chromeFor(requestKey: String, activeScreen: Screen, defaultChrome: ShellChrome): ShellChrome =
        effectiveShellChrome(
            requests = chromeRequests,
            requestKey = requestKey,
            declared = (activeScreen as? ShellChromeScreen)?.shellChrome,
            defaultChrome = defaultChrome,
        )

    /** The title model for the active screen filed under [requestKey]; see [effectiveShellTitle]. */
    fun titleFor(requestKey: String, activeScreen: Screen): TitleBarModel? =
        effectiveShellTitle(
            reports = titleReports,
            requestKey = requestKey,
            declared = (activeScreen as? ShellChromeScreen)?.shellTitle,
        )
}

/**
 * A screen that declares its chrome and title as properties. The shell reads them from the active
 * top screen while it composes, so they apply from the screen's first frame; a
 * [RequestShellChrome] or [ReportShellTitle] call from the screen's content, for state that
 * changes while the screen is shown, still takes precedence.
 */
interface ShellChromeScreen {
    /** The chrome while this screen is on top; null keeps the shell's `defaultChrome`. */
    val shellChrome: ShellChrome? get() = null

    /** The title state while this screen is on top; null falls back to the tab label. */
    val shellTitle: TitleBarModel? get() = null
}

/** Provided by [SageTabShell] around every screen and the shell chrome. */
internal val LocalShellChrome = staticCompositionLocalOf<ShellChromeController> {
    error("No ShellChromeController provided — render screens inside SageTabShell.")
}

/**
 * The request key of the screen currently being composed inside a tab's stack: its tab key and
 * screen key (see [shellRouteKey]). [SageTabShell] provides it per screen inside the tab's
 * `SlideTransition`, so every chrome and title request is attributed to the tab and screen that
 * made it.
 */
internal val LocalShellScreenKey = staticCompositionLocalOf<String> {
    error("No screen key provided — call RequestShellChrome and ReportShellTitle from a screen.")
}

/**
 * Requests [chrome] for the screen that calls this, while that screen is the active route's top
 * screen. The request is registered when the call enters composition and removed when the screen
 * leaves it, so a screen never has to restore the default itself. It applies from the frame after
 * the screen first composes; for chrome known up front, implement [ShellChromeScreen] instead.
 */
@Composable
fun RequestShellChrome(chrome: ShellChrome) {
    val controller = LocalShellChrome.current
    val requestKey = LocalShellScreenKey.current
    DisposableEffect(controller, requestKey, chrome) {
        controller.requestChrome(requestKey, chrome)
        onDispose { controller.removeChrome(requestKey) }
    }
}

/**
 * Reports [model] as the title state of the screen that calls this, while that screen is the
 * active route's top screen. Without a report (or a [ShellChromeScreen.shellTitle]) the shell
 * falls back to the current tab's label.
 */
@Composable
fun ReportShellTitle(model: TitleBarModel) {
    val controller = LocalShellChrome.current
    val requestKey = LocalShellScreenKey.current
    DisposableEffect(controller, requestKey, model) {
        controller.reportTitle(requestKey, model)
        onDispose { controller.removeTitle(requestKey) }
    }
}

/**
 * The chrome the shell renders: the active top screen's request (filed under [requestKey]), else
 * the chrome it [declared] as a [ShellChromeScreen], else [defaultChrome].
 */
internal fun effectiveShellChrome(
    requests: Map<String, ShellChrome>,
    requestKey: String,
    declared: ShellChrome?,
    defaultChrome: ShellChrome,
): ShellChrome = requests[requestKey] ?: declared ?: defaultChrome

/**
 * The title model the shell renders: the active top screen's report (filed under [requestKey]),
 * else the title it [declared] as a [ShellChromeScreen], else null.
 */
internal fun effectiveShellTitle(
    reports: Map<String, TitleBarModel>,
    requestKey: String,
    declared: TitleBarModel?,
): TitleBarModel? = reports[requestKey] ?: declared

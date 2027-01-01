package net.sigmabeta.sage.ui.tabshell

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.staticCompositionLocalOf
import cafe.adriel.voyager.core.screen.Screen
import net.sigmabeta.sage.components.TitleBarModel
import net.sigmabeta.sage.ui.navscaffold.ShellChrome

/** Who filed a chrome or title request: the tab and the screen key within it. */
internal data class ShellRequestKey(val tabKey: String, val screenKey: String)

/**
 * Chrome and title requests keyed by the tab and screen that made them ([ShellRequestKey]), so the
 * same screen key in two tabs files two separate requests.
 *
 * A screen's request only applies while that screen is the shell's active top screen (see
 * [effectiveShellChrome] and [effectiveShellTitle]). Moving to another route therefore resets the
 * chrome to the shell's default without an effect-ordering race, and the outgoing screen's request
 * stops applying the moment the route changes. Requests are registered and removed by
 * [RequestShellChrome] and [ReportShellTitle] as their screen enters and leaves composition.
 */
@Stable
internal class ShellChromeController {
    private val chromeRequests = mutableStateMapOf<ShellRequestKey, ShellChrome>()
    private val titleReports = mutableStateMapOf<ShellRequestKey, TitleBarModel>()

    fun requestChrome(requestKey: ShellRequestKey, chrome: ShellChrome) {
        chromeRequests[requestKey] = chrome
    }

    fun removeChrome(requestKey: ShellRequestKey) {
        chromeRequests.remove(requestKey)
    }

    fun reportTitle(requestKey: ShellRequestKey, model: TitleBarModel) {
        titleReports[requestKey] = model
    }

    fun removeTitle(requestKey: ShellRequestKey) {
        titleReports.remove(requestKey)
    }

    /** The chrome for the active screen filed under [requestKey]; see [effectiveShellChrome]. */
    fun chromeFor(requestKey: ShellRequestKey, activeScreen: Screen, defaultChrome: ShellChrome): ShellChrome =
        effectiveShellChrome(
            requests = chromeRequests,
            requestKey = requestKey,
            declared = (activeScreen as? ShellChromeScreen)?.shellChrome,
            defaultChrome = defaultChrome,
        )

    /** The title model for the active screen filed under [requestKey]; see [effectiveShellTitle]. */
    fun titleFor(requestKey: ShellRequestKey, activeScreen: Screen): TitleBarModel? =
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
    /**
     * The chrome while this screen is on top; null keeps the shell's `defaultChrome`. A non-null
     * value replaces `defaultChrome` whole rather than merging with it, so copy `defaultChrome` to
     * change one flag.
     */
    val shellChrome: ShellChrome? get() = null

    /** The title state while this screen is on top; null falls back to the tab label. */
    val shellTitle: TitleBarModel? get() = null
}

/** Provided by [SageTabShell] around every screen and the shell chrome. */
internal val LocalShellChrome = staticCompositionLocalOf<ShellChromeController> {
    error("No ShellChromeController provided — render screens inside SageTabShell.")
}

/** The shell's `defaultChrome`, for laying out each screen. Provided by [SageTabShell]. */
internal val LocalShellDefaultChrome = compositionLocalOf { ShellChrome.Default }

/**
 * The request key of the screen currently being composed inside a tab's stack: its tab key and
 * screen key. [SageTabShell] provides it per screen inside the tab's screen transition, so every
 * chrome and title request is attributed to the tab and screen that made it.
 */
internal val LocalShellRequestKey = staticCompositionLocalOf<ShellRequestKey> {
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
    val requestKey = LocalShellRequestKey.current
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
    val requestKey = LocalShellRequestKey.current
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
    requests: Map<ShellRequestKey, ShellChrome>,
    requestKey: ShellRequestKey,
    declared: ShellChrome?,
    defaultChrome: ShellChrome,
): ShellChrome = requests[requestKey] ?: declared ?: defaultChrome

/**
 * The title model the shell renders: the active top screen's report (filed under [requestKey]),
 * else the title it [declared] as a [ShellChromeScreen], else null.
 */
internal fun effectiveShellTitle(
    reports: Map<ShellRequestKey, TitleBarModel>,
    requestKey: ShellRequestKey,
    declared: TitleBarModel?,
): TitleBarModel? = reports[requestKey] ?: declared

package net.sigmabeta.sage.webshell

/**
 * Mirrors a shell's routes into browser history and drives the shell from Back/Forward, generic over
 * the app's route type [R]. The app owns its URL scheme: [encode] and [decode] are its codec, and
 * every decision here is made in common code against a [BrowserHistory].
 *
 * - **Shell to browser:** a forward navigation pushes an entry, an in-app pop rewrites the current one.
 *   A route [encode] has no URL for (null or a throw) writes nothing.
 * - **Browser to shell:** `popstate` decodes the location and drives the shell. While it does, reports
 *   from the shell are suppressed, so the entry that already exists is not written twice.
 * - **Ready:** [onShellReady] decodes the loaded URL once, drives the shell to it and rewrites the
 *   entry in canonical form (an undecodable URL becomes [fallback]'s URL). Reports before then are noise.
 * - **Back:** when the current entry has an app entry behind it, [onBackRequested] calls `history.back()`
 *   and the resulting `popstate` applies the route. Otherwise it returns false and the shell pops itself.
 * - **Depth:** each entry the bridge writes is tagged `{[stateTag]: true, depth: n}`, n being the number
 *   of app entries behind it. An entry without the tag (another script's, or a bare value from an older
 *   page) is foreign and counts as depth 0, so Back never walks out of the app. A wrapper reads the current
 *   entry's from [depth].
 * - **External navigation:** reports are ignored while [ShellNavigation.isExternalNavigationPending].
 * - **Decode throwing** is treated as an undecodable URL, never as a crash of the page.
 *
 * @param decorate rewrites every URL the bridge writes (see [preserveQueryParameter]); the default
 *   writes the codec's URL unchanged.
 */
class BrowserHistoryBridge<R : Any>(
    private val history: BrowserHistory,
    private val stateTag: String,
    private val encode: (R) -> String?,
    private val decode: (String) -> R?,
    private val fallback: R,
    private val decorate: (String) -> String = { it },
) : BrowserNavigation<R> {
    private var shell: ShellNavigation<R>? = null

    /** How many app entries are behind the current one. 0 means there is no in-app Back target. */
    private var currentDepth: Int = 0

    /** Read from the entry itself, so it is right before the shell is ready and on another script's entry. */
    override val depth: Int get() = readDepth()

    /** True while a popstate (or the initial URL) is being applied; suppresses write-backs. */
    private var applying: Boolean = false

    /** False until the initial URL has been applied; reports before then are ignored. */
    private var ready: Boolean = false

    init {
        history.onPopState { onPopState() }
    }

    override fun onShellReady(shell: ShellNavigation<R>) {
        this.shell = shell
        currentDepth = readDepth()
        val route = decodeLocation() ?: fallback
        apply(shell, route)
        replaceCurrent(route)
        ready = true
    }

    override fun onRouteChanged(route: R, push: Boolean) {
        val shell = shell ?: return
        if (!ready || applying || shell.isExternalNavigationPending) return
        if (!push) {
            replaceCurrent(route)
        } else {
            pushRoute(route)
        }
    }

    private fun pushRoute(route: R) {
        val url = encodeOrNull(route)
        if (url != null && !isCurrentLocation(url)) {
            currentDepth += 1
            history.push(state(currentDepth), decorate(url))
        }
    }

    override fun onBackRequested(): Boolean {
        if (shell == null || currentDepth <= 0) return false
        history.back()
        return true
    }

    override fun onShellDisposed() {
        shell = null
        ready = false
    }

    private fun onPopState() {
        val shell = shell ?: return
        currentDepth = readDepth()
        val decoded = decodeLocation()
        val route = decoded ?: fallback
        apply(shell, route)
        // An undecodable URL fell back above; rewrite the dead URL so the address bar matches the
        // screen and a reload does not repeat the fallback.
        if (decoded == null) replaceCurrent(route)
    }

    private fun apply(shell: ShellNavigation<R>, route: R) {
        applying = true
        try {
            shell.navigateTo(route)
        } finally {
            applying = false
        }
    }

    @Suppress("TooGenericExceptionCaught") // an app codec must never take the page down
    private fun decodeLocation(): R? = try {
        decode(history.location)
    } catch (_: Exception) {
        null
    }

    @Suppress("TooGenericExceptionCaught")
    private fun encodeOrNull(route: R): String? = try {
        encode(route)
    } catch (_: Exception) {
        null
    }

    private fun replaceCurrent(route: R) {
        val url = encodeOrNull(route) ?: return
        history.replace(state(currentDepth), decorate(url))
    }

    private fun isCurrentLocation(url: String): Boolean {
        val current = history.location
        return current == decorate(url) || current == url
    }

    private fun state(depth: Int): Map<String, Any?> = mapOf(stateTag to true, DEPTH_KEY to depth)

    private fun readDepth(): Int {
        val state = history.readState()?.takeIf { it[stateTag] == true }
        return (state?.get(DEPTH_KEY) as? Number)?.toInt()?.coerceAtLeast(0) ?: 0
    }

    private companion object {
        const val DEPTH_KEY = "depth"
    }
}

package net.sigmabeta.sage.webshell

/**
 * What can show the page, or an app's window, over the whole display. Every decision is
 * [FullscreenSession]'s; a host only forwards.
 */
interface FullscreenHost {
    /** Whether this host can go fullscreen at all. */
    val isSupported: Boolean

    /** Whether to ask now, given what the reader last did; see [grantsFullscreen]. */
    val allowsRequest: Boolean

    /** False while the page is in the background, where a browser ends fullscreen by itself. */
    val isPageVisible: Boolean

    /** Asks to go fullscreen. Granting it is reported through [onChange], and anything else to [onRefused]. */
    fun request(onRefused: () -> Unit)

    /** Asks to go back to the window; the change is reported through [onChange]. */
    fun exit()

    /** Registers [listener] for every change, whoever caused it. */
    fun onChange(listener: (isFullscreen: Boolean) -> Unit)
}

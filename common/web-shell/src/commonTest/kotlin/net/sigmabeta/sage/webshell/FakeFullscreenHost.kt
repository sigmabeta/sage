package net.sigmabeta.sage.webshell

/** A browser whose answers a test gives by hand. */
internal class FakeFullscreenHost(
    override val isSupported: Boolean = true,
    var lastInput: InputKind = InputKind.TOUCH,
    override var isPageVisible: Boolean = true,
) : FullscreenHost {
    var requests = 0
    var exits = 0
    private lateinit var onRefused: () -> Unit
    private lateinit var onChange: (Boolean) -> Unit

    override val allowsRequest: Boolean get() = grantsFullscreen(lastInput)

    override fun request(onRefused: () -> Unit) {
        requests++
        this.onRefused = onRefused
    }

    override fun exit() {
        exits++
    }

    override fun onChange(listener: (isFullscreen: Boolean) -> Unit) {
        onChange = listener
    }

    fun refuse() = onRefused()

    /** The browser reports that the page is now fullscreen, or no longer is. */
    fun report(isFullscreen: Boolean) = onChange(isFullscreen)
}

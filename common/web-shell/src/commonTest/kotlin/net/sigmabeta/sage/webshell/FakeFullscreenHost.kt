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
    private var onHidden: () -> Unit = {}
    private var onReturned: () -> Unit = {}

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

    override fun onPageHidden(onHidden: () -> Unit, onReturned: () -> Unit) {
        this.onHidden = onHidden
        this.onReturned = onReturned
    }

    /** The reader goes to another tab or app. */
    fun hidePage() {
        isPageVisible = false
        onHidden()
    }

    /** The reader is back, but the page hasn't drawn yet. */
    fun showPage() {
        isPageVisible = true
    }

    /** The page has drawn since [showPage], and is still fullscreen. */
    fun settlePage() = onReturned()

    fun refuse() = onRefused()

    /** The browser reports that the page is now fullscreen, or no longer is. */
    fun report(isFullscreen: Boolean) = onChange(isFullscreen)
}

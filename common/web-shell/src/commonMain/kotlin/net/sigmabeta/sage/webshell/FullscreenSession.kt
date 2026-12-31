package net.sigmabeta.sage.webshell

/**
 * Whether the page is fullscreen because the app asked for it, and why it stopped.
 *
 * - [request] asks only when the host allows it, and once at a time. A refusal changes nothing: the app
 *   goes on in its window, and may ask again at the next touch.
 * - The app leaves with [exit], or when the last screen that called [hold] lets go. Neither is reported.
 * - Leaving by any other means while the page is visible, such as the browser's Back or Escape, is
 *   reported to the screen that called [hold] last. Browsers use those keys to leave fullscreen and may
 *   not pass them on, so the screen treats the report as Back.
 * - Fullscreen that ends while the page is hidden is not reported: the reader went to another app or tab. That
 *   holds too when the browser says so only after the reader is back.
 * - Fullscreen that something else on the page started is left alone.
 *
 * One per page: a screen can ask for fullscreen before the one that holds it is shown.
 */
class FullscreenSession(private val host: FullscreenHost) {
    private enum class Phase { WINDOWED, REQUESTED, ACTIVE, EXITING }

    private class Holder(val onLeft: () -> Unit)

    private var phase = Phase.WINDOWED
    private val holders = mutableListOf<Holder>()

    /** Whether the page was hidden since the last [request], and fullscreen may have ended with that. */
    private var wasHidden = false
    private var onActiveChanged: (Boolean) -> Unit = {}

    /** True from the host's report that the page is fullscreen until it is left, or asked to leave. */
    val isActive: Boolean get() = phase == Phase.ACTIVE

    init {
        host.onChange(::onHostChanged)
        host.onPageHidden(onHidden = { wasHidden = true }, onReturned = { wasHidden = false })
    }

    /**
     * Asks to go fullscreen. A browser grants it only inside the reader's touch, so call it straight from
     * the click handler rather than from a coroutine or an effect that follows it.
     */
    fun request() {
        val isAsked = phase == Phase.REQUESTED || phase == Phase.ACTIVE
        if (isAsked || !host.isSupported || !host.allowsRequest) return
        wasHidden = false
        moveTo(Phase.REQUESTED)
        host.request(onRefused = ::onRefused)
    }

    /** Goes back to the window, if [request] left it. */
    fun exit() {
        when (phase) {
            Phase.ACTIVE -> {
                moveTo(Phase.EXITING)
                host.exit()
            }

            // There is nothing to leave yet: onHostChanged leaves once it is granted.
            Phase.REQUESTED -> moveTo(Phase.EXITING)

            Phase.WINDOWED, Phase.EXITING -> Unit
        }
    }

    /**
     * Keeps fullscreen for a screen until the returned function is called; [exit] follows when the last
     * one is. [onLeft] is called when the reader leaves fullscreen while this screen is the last to hold it.
     */
    fun hold(onLeft: () -> Unit): () -> Unit {
        val holder = Holder(onLeft)
        holders += holder
        return { if (holders.remove(holder) && holders.isEmpty()) exit() }
    }

    /** Sets the one [listener] told of each change of [isActive]. */
    fun onActiveChanged(listener: (Boolean) -> Unit) {
        onActiveChanged = listener
    }

    private fun onRefused() {
        if (phase == Phase.REQUESTED || phase == Phase.EXITING) moveTo(Phase.WINDOWED)
    }

    private fun onHostChanged(isFullscreen: Boolean) {
        when {
            isFullscreen && phase == Phase.REQUESTED -> moveTo(Phase.ACTIVE)

            isFullscreen && phase == Phase.EXITING -> host.exit()

            !isFullscreen && phase == Phase.EXITING -> moveTo(Phase.WINDOWED)

            !isFullscreen && phase == Phase.ACTIVE -> {
                moveTo(Phase.WINDOWED)
                if (host.isPageVisible && !wasHidden) holders.lastOrNull()?.onLeft?.invoke()
            }
        }
    }

    private fun moveTo(next: Phase) {
        val wasActive = isActive
        phase = next
        if (isActive != wasActive) onActiveChanged(isActive)
    }
}

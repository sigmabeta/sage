package net.sigmabeta.sage.webshell

import kotlinx.browser.document
import kotlinx.browser.window
import org.w3c.dom.events.Event

/**
 * [FullscreenHost] over the page's root element. Create one per page, before the touch that will ask:
 * it learns the reader's last input from events on `window`.
 *
 * It listens in the capture phase, so it knows of a touch before the canvas handles it. The input can't be
 * read from `window.event` then, which is unset for an event inside a shadow tree, as Compose's canvas is.
 */
class DocumentFullscreen : FullscreenHost {
    private var lastInput = InputKind.NONE
    private val page: dynamic = document
    private val root: dynamic = document.documentElement

    init {
        listOf("pointerdown", "pointerup").forEach { type ->
            window.addEventListener(type, { event: Event ->
                lastInput = inputKindOf(event.asDynamic().pointerType as? String)
            }, true)
        }
        window.addEventListener("keydown", { _: Event -> lastInput = InputKind.KEY }, true)
    }

    override val isSupported: Boolean
        get() = page.fullscreenEnabled == true && root.requestFullscreen != null

    override val allowsRequest: Boolean get() = grantsFullscreen(lastInput)

    override val isPageVisible: Boolean get() = page.visibilityState == "visible"

    override fun request(onRefused: () -> Unit) {
        val options: dynamic = js("({})")
        options.navigationUI = "hide"
        root.requestFullscreen(options).then({ }, { onRefused() })
    }

    override fun exit() {
        // A rejection means that the page is already back in its window.
        if (page.fullscreenElement != null) page.exitFullscreen().then({ }, { })
    }

    override fun onChange(listener: (isFullscreen: Boolean) -> Unit) {
        document.addEventListener("fullscreenchange", { _: Event -> listener(page.fullscreenElement != null) })
    }

    /**
     * A browser sends `fullscreenchange` just before the animation frame callbacks of the same frame, and draws
     * nothing while the page is hidden. So by the second frame after the return it has come, if it was to.
     */
    override fun onPageHidden(onHidden: () -> Unit, onReturned: () -> Unit) {
        var changes = 0
        document.addEventListener("visibilitychange", { _: Event ->
            val change = ++changes
            if (isPageVisible) {
                window.requestAnimationFrame {
                    window.requestAnimationFrame {
                        // Without an element the report is still to come, and it is about the time in hiding.
                        if (change == changes && page.fullscreenElement != null) onReturned()
                    }
                }
            } else {
                onHidden()
            }
        })
    }
}

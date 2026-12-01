package net.sigmabeta.sage.webshell

import kotlin.js.jsTypeOf
import kotlinx.browser.window
import org.w3c.dom.events.Event

/**
 * [BrowserHistory] over `window.history` and `window.location`. Forwards only; the tagging, depth
 * and write-back rules are common code.
 */
class WindowHistory : BrowserHistory {
    override val initialSearch: String = window.location.search

    override val location: String
        get() = window.location.pathname + window.location.search

    override fun readState(): Map<String, Any?>? {
        val state: dynamic = window.history.state
        if (state == null || jsTypeOf(state) != "object") return null
        val keys = js("Object").keys(state).unsafeCast<Array<String>>()
        val result = HashMap<String, Any?>()
        for (key in keys) result[key] = state[key]
        return result
    }

    override fun push(state: Map<String, Any?>, url: String) {
        window.history.pushState(toJsObject(state), "", url)
    }

    override fun replace(state: Map<String, Any?>, url: String) {
        window.history.replaceState(toJsObject(state), "", url)
    }

    override fun back() {
        window.history.back()
    }

    override fun onPopState(listener: () -> Unit) {
        window.addEventListener("popstate", { _: Event -> listener() })
    }

    private fun toJsObject(state: Map<String, Any?>): dynamic {
        val result: dynamic = js("({})")
        for ((key, value) in state) result[key] = value
        return result
    }
}

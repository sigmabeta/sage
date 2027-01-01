package net.sigmabeta.sage.ui.tabshell

import net.sigmabeta.sage.webshell.BrowserHistory

/** Minimal session history: `back()` is asynchronous until [settle] fires the popstate, unless [isImmediate]. */
internal class FakeBrowserHistory(initialUrl: String) : BrowserHistory {
    data class Entry(val url: String, val state: Map<String, Any?>?)

    val entries = mutableListOf(Entry(initialUrl, null))
    var index = 0
        private set
    var pushes = 0
        private set
    var replaces = 0
        private set
    var backCalls = 0
        private set
    private var pendingBacks = 0

    /** Whether `back()` arrives before it returns, as it may on a host that isn't a browser. */
    var isImmediate = false
    private val listeners = mutableListOf<() -> Unit>()

    override val initialSearch: String = ""
    override val location: String get() = entries[index].url
    val current: Entry get() = entries[index]

    override fun readState(): Map<String, Any?>? = current.state

    override fun push(state: Map<String, Any?>, url: String) {
        while (entries.size > index + 1) entries.removeAt(entries.size - 1)
        entries.add(Entry(url, state))
        index++
        pushes++
    }

    override fun replace(state: Map<String, Any?>, url: String) {
        entries[index] = Entry(url, state)
        replaces++
    }

    override fun back() {
        backCalls++
        pendingBacks++
        if (isImmediate) settle()
    }

    override fun onPopState(listener: () -> Unit) {
        listeners += listener
    }

    /** Completes pending `back()` calls, each firing a popstate, like the browser's traversal. */
    fun settle() {
        while (pendingBacks > 0) {
            pendingBacks--
            if (index > 0) {
                index--
                firePopState()
            }
        }
    }

    /** The user pressing the browser's Forward button. */
    fun forward() {
        if (index < entries.size - 1) {
            index++
            firePopState()
        }
    }

    /** A traversal onto the entry at [target], like `history.go`. */
    fun traverseTo(target: Int) {
        index = target
        firePopState()
    }

    private fun firePopState() = listeners.toList().forEach { it() }
}

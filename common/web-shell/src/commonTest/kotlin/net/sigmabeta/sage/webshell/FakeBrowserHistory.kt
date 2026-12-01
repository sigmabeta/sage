package net.sigmabeta.sage.webshell

/** A session history that behaves like a browser's: `back()` is asynchronous until [settle] runs. */
class FakeBrowserHistory(
    initialUrl: String,
    initialState: Any? = null,
) : BrowserHistory {
    data class Entry(val url: String, val state: Any?)

    val entries = mutableListOf(Entry(initialUrl, initialState))
    var index = 0
        private set
    var backCalls = 0
        private set
    var pushes = 0
        private set
    var replaces = 0
        private set
    private var pendingBacks = 0
    private val listeners = mutableListOf<() -> Unit>()
    override val initialSearch: String = searchOf(initialUrl)

    override val location: String get() = entries[index].url.substringBefore('#')

    val current: Entry get() = entries[index]

    override fun readState(): Map<String, Any?>? {
        @Suppress("UNCHECKED_CAST")
        return current.state as? Map<String, Any?>
    }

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
    }

    override fun onPopState(listener: () -> Unit) {
        listeners += listener
    }

    /** Completes every pending `back()` (each fires a popstate), like the browser's later traversal. */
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

    /** Another script, or the user, adds an entry the bridge did not write. */
    fun foreignPush(url: String, state: Any? = null) {
        while (entries.size > index + 1) entries.removeAt(entries.size - 1)
        entries.add(Entry(url, state))
        index++
    }

    /** Traversal onto an absolute entry, like `history.go`. */
    fun traverseTo(target: Int) {
        index = target
        firePopState()
    }

    private fun firePopState() = listeners.toList().forEach { it() }

    private fun searchOf(url: String): String {
        val query = url.substringBefore('#').substringAfter('?', "")
        return if (query.isEmpty()) "" else "?$query"
    }
}

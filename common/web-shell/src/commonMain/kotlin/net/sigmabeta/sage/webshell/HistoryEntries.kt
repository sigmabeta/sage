package net.sigmabeta.sage.webshell

/**
 * The app's entries in [history]: writes them, tagged with [stateTag], and knows each one's depth and the
 * address behind it.
 *
 * An entry's state is `{[stateTag]: true, depth: n, behind: address}`. The address behind is left out when there
 * is none or it is unknown. It is right when it is written and goes out of date when the entry behind is
 * rewritten, so an entry seen since [forget] counts more than a stored address, and [arrive] corrects that.
 */
internal class HistoryEntries(private val history: BrowserHistory, private val stateTag: String) {
    /** The address of each entry seen since [forget], by its depth. */
    private val seen = mutableMapOf<Int, String>()

    /** The current entry's state, or null for an entry of another script. */
    private val ownState: Map<String, Any?>? get() = history.readState()?.takeIf { it[stateTag] == true }

    /** How many app entries are behind the current one, read from the entry itself; 0 for another script's. */
    val depth: Int get() = (ownState?.get(DEPTH_KEY) as? Number)?.toInt()?.coerceAtLeast(0) ?: 0

    /** The address of the entry behind the current one, or null when there is none or it is unknown. */
    val behind: String?
        get() {
            val state = ownState
            val depth = depth
            return if (state == null || depth == 0) null else seen[depth - 1] ?: storedBehind(state)
        }

    /** Forgets what was seen. The stored addresses remain. */
    fun forget() = seen.clear()

    /** The browser moved to the current entry. */
    fun arrive() {
        val state = ownState
        if (state == null) {
            // Depths count from another script's entry again, so those seen may be of other entries.
            forget()
            return
        }
        if (behind != storedBehind(state)) history.replace(newState(depth, behind), history.location)
        seen[depth] = history.location
    }

    /** Adds an entry after the current one, dropping those ahead as the browser does. */
    fun push(url: String) {
        val depth = depth
        val address = history.location
        if (ownState == null) forget() else seen[depth] = address
        seen.keys.removeAll { it > depth }
        history.push(newState(depth + 1, address), url)
        seen[depth + 1] = history.location
    }

    /** Rewrites the current entry. */
    fun replace(url: String) {
        if (ownState == null) forget()
        history.replace(newState(depth, behind), url)
        seen[depth] = history.location
    }

    private fun storedBehind(state: Map<String, Any?>): String? =
        (state[BEHIND_KEY] as? String)?.takeIf { it.isNotEmpty() }

    private fun newState(depth: Int, behind: String?): Map<String, Any?> = buildMap {
        put(stateTag, true)
        put(DEPTH_KEY, depth)
        if (behind != null) put(BEHIND_KEY, behind)
    }

    private companion object {
        const val DEPTH_KEY = "depth"
        const val BEHIND_KEY = "behind"
    }
}

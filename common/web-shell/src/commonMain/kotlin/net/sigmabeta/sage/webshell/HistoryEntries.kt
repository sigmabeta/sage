package net.sigmabeta.sage.webshell

import kotlin.random.Random

/**
 * The app's entries in [history]: writes them, tagged with [stateTag], and knows each one's depth and the
 * address behind it.
 *
 * An entry's state is `{[stateTag]: true, depth: n, behind: address, run: id}`. The address behind is left out
 * when there is none or it is unknown. It is right when it is written and goes out of date when the entry behind
 * is rewritten, so an entry seen since [load] counts more than a stored address, and [arrive] corrects that.
 *
 * Depths count from 0 again at another script's entry, so a depth names an entry only within its run: the entries
 * from one such place to the next. A run that starts while the page is loaded gets an id. The first one has none,
 * and neither have the entries of older versions.
 */
internal class HistoryEntries(private val history: BrowserHistory, private val stateTag: String) {
    /** An entry as it was last seen: its address, and the one stored as behind it. */
    private data class Seen(val address: String, val behind: String?)

    /** The entries seen since [load], by run and depth. */
    private val seen = mutableMapOf<String?, MutableMap<Int, Seen>>()

    /** Whether the page was loaded on another script's entry, which has not been written yet. */
    private var startsHere = false

    /** The current entry's state, or null for an entry of another script. */
    private val ownState: Map<String, Any?>? get() = history.readState()?.takeIf { it[stateTag] == true }

    /** How many app entries are behind the current one, read from the entry itself; 0 for another script's. */
    val depth: Int get() = (ownState?.get(DEPTH_KEY) as? Number)?.toInt()?.coerceAtLeast(0) ?: 0

    /** The address of the entry behind the current one, or null when there is none or it is unknown. */
    val behind: String?
        get() {
            val state = ownState
            val depth = depth
            if (state == null || depth == 0) return null
            return seen[runOf(state)]?.get(depth - 1)?.address ?: state.text(BEHIND_KEY)
        }

    /** Starts over on the current entry, as a page that has just been loaded. */
    fun load() {
        seen.clear()
        startsHere = ownState == null
        arrive()
    }

    /** The browser moved to the current entry. */
    fun arrive() {
        val state = ownState ?: return
        val run = runOf(state)
        val behind = behind
        if (behind != state.text(BEHIND_KEY)) {
            history.replace(newState(depth, behind, state.text(RUN_KEY)), history.location)
        }
        remember(run, behind)
    }

    /** Adds an entry after the current one, dropping those ahead as the browser does. */
    fun push(url: String) {
        val depth = depth
        val address = history.location
        val run = runToWrite()
        seen[run]?.keys?.removeAll { it > depth }
        history.push(newState(depth + 1, address, run.takeIf { it != LOADED_RUN }), url)
        remember(run, address)
    }

    /** Rewrites the current entry. */
    fun replace(url: String) {
        val run = runToWrite()
        val behind = behind
        history.replace(newState(depth, behind, run.takeIf { it != LOADED_RUN }), url)
        remember(run, behind)
    }

    private fun remember(run: String?, behind: String?) {
        seen.getOrPut(run) { mutableMapOf() }[depth] = Seen(history.location, behind)
    }

    /**
     * The run of the current entry, of which [state] is the state. Without an id it is the [LOADED_RUN] if this is
     * exactly an entry written for that, and else the one from before.
     */
    private fun runOf(state: Map<String, Any?>): String? = state.text(RUN_KEY) ?: LOADED_RUN.takeIf {
        seen[LOADED_RUN]?.get(depth) == Seen(history.location, state.text(BEHIND_KEY))
    }

    /** The run an entry written from the current one is in: the same, or a new one after another script's entry. */
    private fun runToWrite(): String? {
        val state = ownState
        return if (state == null) newRun() else runOf(state)
    }

    /** A page load's first run needs no id while the page is loaded. Any other is told apart by a random one. */
    private fun newRun(): String =
        if (startsHere) LOADED_RUN.also { startsHere = false } else Random.nextLong().toULong().toString(RADIX)

    private fun Map<String, Any?>.text(key: String): String? = (get(key) as? String)?.takeIf { it.isNotEmpty() }

    private fun newState(depth: Int, behind: String?, run: String?): Map<String, Any?> = buildMap {
        put(stateTag, true)
        put(DEPTH_KEY, depth)
        if (behind != null) put(BEHIND_KEY, behind)
        if (run != null) put(RUN_KEY, run)
    }

    private companion object {
        const val DEPTH_KEY = "depth"
        const val BEHIND_KEY = "behind"
        const val RUN_KEY = "run"
        const val RADIX = 36

        /** The run that starts where the page was loaded, when that was another script's entry. Never stored. */
        const val LOADED_RUN = ""
    }
}

package net.sigmabeta.sage.webshell

/**
 * The browser's session history as the bridge sees it. Every decision lives in common code; the
 * `jsMain` adapter only forwards to `window.history` / `window.location` and `popstate`.
 *
 * State is a flat map so common code can tag and read it. [readState] returns null for anything that
 * is not a plain object (no state, a bare number, a string), which the bridge treats as foreign.
 */
interface BrowserHistory {
    /** The current pathname plus query string (no fragment), e.g. `/library?x=1`. */
    val location: String

    /** The query string of the page as it was first loaded, including the leading `?`, or empty. */
    val initialSearch: String

    /** The current entry's state, or null when it is absent or not a plain object. */
    fun readState(): Map<String, Any?>?

    /** Adds a new entry at [url] carrying [state]. */
    fun push(state: Map<String, Any?>, url: String)

    /** Rewrites the current entry to [url] carrying [state]. */
    fun replace(state: Map<String, Any?>, url: String)

    /** Asks the browser to go back one entry; the result arrives later as a pop-state callback. */
    fun back()

    /** Registers [listener] for every `popstate` (Back, Forward or a traversal). */
    fun onPopState(listener: () -> Unit)
}

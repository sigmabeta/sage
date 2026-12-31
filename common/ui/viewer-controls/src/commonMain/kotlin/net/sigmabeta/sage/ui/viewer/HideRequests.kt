package net.sigmabeta.sage.ui.viewer

/**
 * Counts the viewers in one window that want its system bars hidden. Two are composed at once while one
 * opens over another, and the bars may only come back when neither wants them hidden.
 */
internal class HideRequests {
    private var count = 0

    fun add() {
        count++
    }

    /** Takes back one [add]. Returns true when it was the last, so the bars can be shown again. */
    fun remove(): Boolean {
        count--
        return count == 0
    }
}

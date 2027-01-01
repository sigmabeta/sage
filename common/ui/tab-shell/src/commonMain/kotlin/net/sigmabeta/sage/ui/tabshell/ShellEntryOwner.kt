package net.sigmabeta.sage.ui.tabshell

/**
 * Which screen the current history entry belongs to, and which route reports are still due.
 *
 * The shell reports a route once it has composed it. A change of the stack that must write its entries at once
 * (see [ShellStackEditor]) first catches up with a report still due, and does its own early: the report that
 * the composition then makes is skipped.
 */
internal class ShellEntryOwner(private val history: ShellHistory) {
    /** The screen whose route the browser was last given. */
    private var ownerKey: ShellRequestKey? = null

    private val replaceNextReport = ReplaceNextReport()

    /** The screens reported before their composition. */
    private val reportedEarly = mutableSetOf<ShellRequestKey>()

    fun isOwner(key: ShellRequestKey): Boolean = ownerKey == key

    /** The next report rewrites the current entry. */
    fun replaceNext() = replaceNextReport.mark()

    /** The report of a composition that shows the screen [key] with [route]. Returns false if it was done. */
    fun report(key: ShellRequestKey, route: ShellTarget): Boolean {
        val push = !replaceNextReport.consume()
        val isDone = reportedEarly.remove(key) && push
        // The composition of a screen that was on top in between can still come before the owner's.
        if (isOwner(key) || !isDone) reportedEarly.clear()
        if (!isDone) {
            ownerKey = key
            history.report(route, push, key.screenKey)
        }
        return !isDone
    }

    /** Makes the report of the top screen [key] now, if it is still due. */
    fun catchUp(key: ShellRequestKey, route: ShellTarget) {
        if (isOwner(key) && !replaceNextReport.isMarked) return
        report(key, route)
        reportedEarly += key
    }

    /** The entry is the screen [key]'s from now on, which the composition has yet to show. */
    fun handOver(key: ShellRequestKey) {
        ownerKey = key
        reportedEarly += key
    }
}

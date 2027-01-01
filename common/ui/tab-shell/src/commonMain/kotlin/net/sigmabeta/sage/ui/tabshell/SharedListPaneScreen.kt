package net.sigmabeta.sage.ui.tabshell

/**
 * A screen that names the list pane it shows when wide.
 *
 * Two screens whose [listPaneKey] is equal swap without a slide at
 * [net.sigmabeta.sage.list.WidthClass.EXPANDED] on push, pop and browser Back and Forward, so the
 * list pane looks still while the screen changes.
 */
interface SharedListPaneScreen {
    /** Equal on two screens that show the same list pane when wide. */
    val listPaneKey: String
}

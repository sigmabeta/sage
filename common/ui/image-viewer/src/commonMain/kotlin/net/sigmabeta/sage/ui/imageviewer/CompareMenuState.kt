package net.sigmabeta.sage.ui.imageviewer

/** Lets the view's own keys know that a picker's menu is open, and close it without leaving. */
internal class CompareMenuState {
    var isOpen: Boolean = false
    var dismiss: () -> Unit = {}

    /** Keys whose current press a menu has spent, and that nothing may act on until they are released. */
    val spent = SpentKeys()
}

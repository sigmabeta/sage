package net.sigmabeta.sage.ui.imageviewer

/** Lets the view's own keys know that a picker's menu is open, and close it without leaving. */
internal class CompareMenuState(val repeats: KeyRepeats = KeyRepeats { false }) {
    /** Leaves the view. An Escape that went down before a menu opened is not its to finish after. */
    val leave = ActOnRelease()

    var isOpen: Boolean = false
        set(value) {
            field = value
            if (value) leave.forget()
        }

    var dismiss: () -> Unit = {}

    /** Closes the menu if one is open, and says whether it did. */
    fun dismissIfOpen(): Boolean = isOpen.also { if (it) dismiss() }
}

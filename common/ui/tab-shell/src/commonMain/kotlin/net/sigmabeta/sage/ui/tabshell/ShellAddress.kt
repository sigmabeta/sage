package net.sigmabeta.sage.ui.tabshell

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * An address the browser applied: the one the page was loaded with, or one reached with Back or Forward. Each
 * is a new instance, also when it names what is shown already, so it can be the key of an effect.
 *
 * The shell offers it to every screen. One that follows addresses checks that [target] is its own, and then
 * calls [take].
 */
@Stable
class ShellAddress internal constructor(
    /** What the address names, without a back stack. */
    val target: ShellTarget,
    /** The route shown before, or null for the address the page was loaded with. */
    val from: ShellTarget?,
) {
    /**
     * True until [take]. It is snapshot state, so a list can show the item an address names at once, while its
     * selection still follows.
     */
    var isPending: Boolean by mutableStateOf(true)
        private set

    /** Marks the address as followed. Returns whether it was pending, so that it is followed once. */
    fun take(): Boolean = isPending.also { isPending = false }
}

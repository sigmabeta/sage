package net.sigmabeta.sage.ui.tabshell

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import cafe.adriel.voyager.core.screen.Screen

/** The shell's side of the calls that are only right from the top screen; [caller] is who made them. */
internal interface ShellStackEdits {
    fun rearrange(caller: ShellRequestKey, stack: List<Screen>, open: Screen?)

    fun openInPlace(caller: ShellRequestKey, screen: Screen)
}

/** Provided by [SageTabShell] around the tabs; there is no sensible default. */
internal val LocalShellStackEdits = staticCompositionLocalOf<ShellStackEdits> {
    error("No ShellStackEdits provided — render tabs inside SageTabShell.")
}

/**
 * The shell's navigator as the screen [caller] has it: the same, but the shell knows who rearranges the stack.
 * A screen that is being left still runs its effects, and would change the stack or the entry of the next one.
 */
private class ShellScreenNavigator(
    shell: ShellNavigator,
    private val edits: ShellStackEdits,
    private val caller: ShellRequestKey,
) : ShellNavigator by shell {
    override fun rearrange(stack: List<Screen>, open: Screen?) = edits.rearrange(caller, stack, open)

    override fun openInPlace(screen: Screen) = edits.openInPlace(caller, screen)
}

/** [shell] for the screen filed under [caller]. */
@Composable
internal fun rememberScreenNavigator(shell: ShellNavigator, caller: ShellRequestKey): ShellNavigator {
    val edits = LocalShellStackEdits.current
    return remember(shell, edits, caller) { ShellScreenNavigator(shell, edits, caller) }
}

package net.sigmabeta.sage.ui.tabshell

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * A native route waiting to open the app, supplied by an app entry point.
 *
 * Android offers the intent's URI from `onCreate`/`onNewIntent`; desktop offers its launch argument
 * before the window opens. Unlike SAGE's browser bridge this seam has no reverse direction: the
 * browser owns its URL, but an intent or a launch argument is a one-shot request, so the shell
 * applies it to its navigator through [ShellDeepLinkEffect] and calls [consume].
 */
interface ShellDeepLinkSource {
    /** The target to apply, or null when there is nothing to do. */
    val pending: StateFlow<ShellTarget?>

    /**
     * Called by the shell after [applied] has been applied. A recreated host (process restore or
     * other recreation, a reopened window) must not replay a link the user already followed.
     *
     * The applied target is passed so an offer made while it was being applied is not cleared:
     * only a pending target equal to [applied] is consumed.
     */
    fun consume(applied: ShellTarget)
}

/**
 * [ShellDeepLinkSource] whose target is set by the host and cleared by the shell.
 *
 * Android keeps one per Activity, so an outgoing shell cannot consume the next launch's link;
 * desktop creates one from the process arguments. [offer] ignores null because a plain launcher
 * intent (`intent.data == null`) must not clear an unconsumed link.
 */
class MutableShellDeepLinkSource(initial: ShellTarget? = null) : ShellDeepLinkSource {
    private val mutablePending = MutableStateFlow(initial)

    override val pending: StateFlow<ShellTarget?> = mutablePending.asStateFlow()

    /** Offers [target]; a null target (an ordinary launch) leaves any pending link alone. */
    fun offer(target: ShellTarget?) {
        if (target != null) mutablePending.value = target
    }

    override fun consume(applied: ShellTarget) {
        // Compare and set so an offer made while [applied] was being applied stays pending.
        mutablePending.compareAndSet(expect = applied, update = null)
    }
}

/**
 * Applies each pending [ShellDeepLinkSource] target once through [navigator]'s `navigateTo`, then
 * consumes it so a recreated host cannot replay it. Does nothing while either [source] or
 * [navigator] is null.
 *
 * Apps pass their source and the shell's navigator themselves; there is no CompositionLocal. A
 * host above the shell can pass a holder that is null until the shell provides its navigator, and
 * a root screen can pass `LocalShellNavigator.current`.
 */
@Composable
fun ShellDeepLinkEffect(source: ShellDeepLinkSource?, navigator: ShellNavigator?) {
    LaunchedEffect(source, navigator) {
        if (source == null || navigator == null) return@LaunchedEffect
        source.pending.collect { target ->
            if (target != null) {
                navigator.navigateTo(target)
                source.consume(target)
            }
        }
    }
}

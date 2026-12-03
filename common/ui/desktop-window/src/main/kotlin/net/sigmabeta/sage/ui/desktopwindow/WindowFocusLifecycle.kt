package net.sigmabeta.sage.ui.desktopwindow

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry

/**
 * The desktop counterpart of Android's activity lifecycle: window focus is the platform's
 * foreground signal.
 *
 * The returned owner is `RESUMED` while the window has focus and `STARTED` (which dispatches
 * `ON_PAUSE`) while it does not, so a still-composed screen receives the same pair as a
 * backgrounded Android screen. The owner is destroyed when the caller leaves composition.
 *
 * Call it inside the window's content. An app that also needs focus outside Compose creates a
 * [WindowFocus] at startup and uses the overload that takes it instead.
 */
@Composable
fun rememberWindowFocusLifecycleOwner(): LifecycleOwner {
    val windowFocus = remember { WindowFocus() }
    windowFocus.TrackWindowFocus()
    return rememberWindowFocusLifecycleOwner(windowFocus)
}

/**
 * A lifecycle owner driven by [windowFocus], so the screen lifecycle and any service observing
 * [WindowFocus.focused] share one source of truth. This does not feed [windowFocus]: call
 * [WindowFocus.TrackWindowFocus] in the window's content as well. States are as for the overload
 * without arguments.
 */
@Composable
fun rememberWindowFocusLifecycleOwner(windowFocus: WindowFocus): LifecycleOwner {
    val owner = remember { WindowFocusLifecycleOwner() }
    // The current value applies in the first frame, so the owner never sits in INITIALIZED.
    SideEffect { owner.setFocused(windowFocus.focused.value) }

    LaunchedEffect(owner, windowFocus) {
        windowFocus.focused.collect(owner::setFocused)
    }

    DisposableEffect(owner) {
        onDispose { owner.destroy() }
    }

    return owner
}

/** A [LifecycleOwner] whose only inputs are window focus and disposal. */
private class WindowFocusLifecycleOwner : LifecycleOwner {
    private val registry = LifecycleRegistry(this)

    override val lifecycle: Lifecycle = registry

    fun setFocused(focused: Boolean) {
        registry.currentState = if (focused) Lifecycle.State.RESUMED else Lifecycle.State.STARTED
    }

    fun destroy() {
        registry.currentState = Lifecycle.State.DESTROYED
    }
}

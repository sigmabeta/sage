package net.sigmabeta.sage.ui.tabshell

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier

/**
 * The platform's whole-window Back input.
 *
 * The shell enables [Handler] only at a non-home tab root, where it owns Back: Voyager's inner
 * `Navigator` pops a pushed screen itself, so the two are not double-popped, and at the home root
 * the request goes to the system (on Android, predictive back-to-home) rather than to the shell's
 * `onOuterBack`. Desktop implementations may ignore `enabled`: nothing else pops a screen there,
 * and the shared policy decides Pop / SelectHome / Outer at every level.
 *
 * [wrap] contributes window-level input that is not a lifecycle callback — the desktop mouse back
 * button is a pointer gesture, so it needs a modifier around the shell rather than a handler.
 */
interface ShellPlatformBack {
    @Composable
    fun Handler(enabled: Boolean, onBack: () -> Unit)

    /** Adds platform Back input to [base]; the default adds nothing. */
    fun wrap(base: Modifier, onBack: () -> Unit): Modifier = base
}

/** The no-op implementation used by the JVM and JS defaults and by previews without Back input. */
internal object NoopShellPlatformBack : ShellPlatformBack {
    @Composable
    override fun Handler(enabled: Boolean, onBack: () -> Unit) = Unit
}

/** The platform's default Back input: Android's system Back, or a no-op on JVM and JS. */
internal expect fun defaultShellPlatformBack(): ShellPlatformBack

/**
 * Provided by the app host where the platform needs wiring (desktop provides
 * [DesktopShellPlatformBack] for its Back keys and mouse button). Defaults to the platform's own
 * input.
 */
val LocalShellPlatformBack = staticCompositionLocalOf<ShellPlatformBack> {
    defaultShellPlatformBack()
}

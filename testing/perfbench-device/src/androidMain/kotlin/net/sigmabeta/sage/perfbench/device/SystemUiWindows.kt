package net.sigmabeta.sage.perfbench.device

import android.accessibilityservice.AccessibilityServiceInfo
import android.app.UiAutomation
import android.graphics.Rect
import android.view.accessibility.AccessibilityWindowInfo
import androidx.test.platform.app.InstrumentationRegistry

/** How long the accessibility manager may take to list every window once the flag below is on. */
private const val WINDOW_FLAG_DELAY_MS = 100L

/**
 * The screen regions system UI windows occupy right now, in screen coordinates: the status bar, the
 * navigation bar and any other [AccessibilityWindowInfo.TYPE_SYSTEM] window. Read fresh on every
 * position, because a bar can hide while a list settles.
 *
 * Only system windows count: the app's own window, a dialog's or the input method's overlap content
 * a user can still see, and dropping their labels would lose the position's fingerprint.
 *
 * Throws when the window list cannot be read at all; the caller decides what a position means then.
 */
internal fun systemUiCovered(): List<Bounds> {
    val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
    return automation.windows.ifEmpty {
        // A connection that never asked for interactive windows reports neither the active window nor
        // a system one. UiAutomator sets this flag when it resolves a UiAutomation, but a read that
        // comes before any of its queries would otherwise see an empty list and silently cover
        // nothing, so turn it on here too and give the change a moment to land.
        turnOnInteractiveWindows(automation)
        automation.windows
    }.filter { it.type == AccessibilityWindowInfo.TYPE_SYSTEM }
        .map { window -> Rect().also { window.getBoundsInScreen(it) }.toBounds() }
}

private fun turnOnInteractiveWindows(automation: UiAutomation) {
    val info = automation.serviceInfo ?: return
    if (info.flags and AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS != 0) return
    info.flags = info.flags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
    automation.serviceInfo = info
    Thread.sleep(WINDOW_FLAG_DELAY_MS)
}

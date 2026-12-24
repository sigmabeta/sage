package net.sigmabeta.sage.ui.tabshell

import android.app.Activity
import android.content.res.Configuration
import android.provider.Settings
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import net.sigmabeta.sage.ui.navscaffold.NAV_BAR_TAG
import kotlin.math.abs

/**
 * Waits until the nav bar stands where the open keyboard leaves it. The keyboard slides in on the
 * device's own time, which the test clock does not drive, and pushes the bar up as it does: a tap
 * aimed at the bar meanwhile lands beside it.
 */
@OptIn(ExperimentalTestApi::class)
internal fun ComposeUiTest.waitForKeyboard() = waitUntil("the nav bar stands on the keyboard", KEYBOARD_TIMEOUT_MS) {
    val keyboard = runOnUiThread { openKeyboardHeight() } ?: return@waitUntil false
    val bar = onNodeWithTag(NAV_BAR_TAG).fetchSemanticsNode()
    abs(bar.root!!.semanticsOwner.rootSemanticsNode.size.height - keyboard - bar.boundsInRoot.bottom) < 1f
}

/** The height the keyboard has or is sliding to, 0 where the device shows none, null before it is asked in. */
private fun openKeyboardHeight(): Int? {
    val activity = ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED).first()
    val insets = ViewCompat.getRootWindowInsets(activity.window.decorView)
    return when {
        insets?.isVisible(WindowInsetsCompat.Type.ime()) == true ->
            insets.getInsets(WindowInsetsCompat.Type.ime()).bottom

        activity.showsSoftKeyboard() -> null

        else -> 0
    }
}

/** False with a hardware keyboard, as an Emulator may have, unless its user also wants the one on screen. */
private fun Activity.showsSoftKeyboard(): Boolean =
    resources.configuration.keyboard == Configuration.KEYBOARD_NOKEYS ||
        Settings.Secure.getInt(contentResolver, SHOW_KEYBOARD_ANYWAY, 0) == 1

/** `Settings.Secure.SHOW_IME_WITH_HARD_KEYBOARD`, which the SDK hides. */
private const val SHOW_KEYBOARD_ANYWAY = "show_ime_with_hard_keyboard"
private const val KEYBOARD_TIMEOUT_MS = 10_000L

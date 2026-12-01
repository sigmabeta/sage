package net.sigmabeta.sage.ui.desktopwindow

import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.isBackPressed
import androidx.compose.ui.input.pointer.pointerInput

/**
 * Routes a press of the mouse "back" side-button to [onBack].
 *
 * Desktop only: Compose desktop surfaces that button through `PointerButtons.isBackPressed`, while
 * Android's `ViewRootImpl` already turns it into a Back key press, so using this there would go back
 * twice for one click. Button state is only read, never consumed, so primary and secondary clicks
 * are untouched. [onBack] fires on the rising edge: once per physical press, not for every pointer
 * event while the button stays down.
 */
fun Modifier.backMouseButton(onBack: () -> Unit): Modifier = pointerInput(onBack) {
    awaitPointerEventScope {
        var backHeld = false
        while (true) {
            val backPressed = awaitPointerEvent().buttons.isBackPressed
            if (backPressed && !backHeld) {
                onBack()
            }
            backHeld = backPressed
        }
    }
}

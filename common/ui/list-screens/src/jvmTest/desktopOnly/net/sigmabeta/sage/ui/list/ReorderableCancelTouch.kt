package net.sigmabeta.sage.ui.list

import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SkikoComposeUiTest
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput

/**
 * Cancels the touch gesture in progress. The test library's `cancel()` only forgets its own gesture on
 * the desktop and sends nothing, so this also cancels it in the scene, as a real host does. The content
 * gets the same cancel as from an Android `ACTION_CANCEL`.
 */
@OptIn(ExperimentalTestApi::class, InternalComposeUiApi::class)
internal fun ComposeUiTest.cancelTouch() {
    onRoot().performTouchInput { cancel() }
    runOnUiThread { (this as SkikoComposeUiTest).scene.cancelPointerInput() }
}

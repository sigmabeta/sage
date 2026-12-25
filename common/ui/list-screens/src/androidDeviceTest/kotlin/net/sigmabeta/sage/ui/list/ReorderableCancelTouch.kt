package net.sigmabeta.sage.ui.list

import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput

/** Cancels the touch gesture in progress, with an `ACTION_CANCEL`. */
@OptIn(ExperimentalTestApi::class)
internal fun ComposeUiTest.cancelTouch() {
    onRoot().performTouchInput { cancel() }
}

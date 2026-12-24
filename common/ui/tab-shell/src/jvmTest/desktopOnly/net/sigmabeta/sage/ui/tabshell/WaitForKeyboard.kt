package net.sigmabeta.sage.ui.tabshell

import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi

/** The desktop has no soft keyboard. The device's own version of this waits for it. */
@OptIn(ExperimentalTestApi::class)
@Suppress("UnusedReceiverParameter")
internal fun ComposeUiTest.waitForKeyboard() = Unit

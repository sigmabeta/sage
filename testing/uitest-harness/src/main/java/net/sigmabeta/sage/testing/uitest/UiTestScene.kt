package net.sigmabeta.sage.testing.uitest

import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi

/** Runs Compose's first-generation UI test with the scene [config] asks for. */
@OptIn(ExperimentalTestApi::class)
internal expect fun runUiTestScene(config: UiTestConfig, block: suspend ComposeUiTest.() -> Unit)

/**
 * The layout width in dp the spec runs at: from [config] on the desktop, from the real window on a
 * device.
 */
internal expect fun platformLayoutWidthDp(config: UiTestConfig): Float

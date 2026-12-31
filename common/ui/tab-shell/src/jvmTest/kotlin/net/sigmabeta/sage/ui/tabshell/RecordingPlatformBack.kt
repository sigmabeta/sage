@file:OptIn(androidx.compose.ui.test.ExperimentalTestApi::class)

package net.sigmabeta.sage.ui.tabshell

import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText

/** Records the platform Back handler the shell installs. */
internal class RecordingPlatformBack : ShellPlatformBack {
    var lastEnabled: Boolean? = null
    var lastOnBack: (() -> Unit)? = null

    @Composable
    override fun Handler(enabled: Boolean, onBack: () -> Unit) {
        SideEffect {
            lastEnabled = enabled
            lastOnBack = onBack
        }
    }
}

/** Advances the test clock past shell animations and waits for idle. */
internal fun ComposeUiTest.settle() {
    mainClock.advanceTimeBy(3_000)
    waitForIdle()
}

/** The nav item with [label], rail item or bottom-bar item. */
internal fun ComposeUiTest.navItem(label: String) = onNode(hasText(label) and hasClickAction())

/**
 * The registry hands out live maps, which tearing the shell down would empty; a real host
 * writes them out first.
 */
internal fun copyOf(saved: Any?): Any? = when (saved) {
    is Map<*, *> -> saved.mapValues { (_, value) -> copyOf(value) }
    is List<*> -> saved.map(::copyOf)
    else -> saved
}

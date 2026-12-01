package net.sigmabeta.sage.ui.desktopwindow

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.WindowInfo
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalTestApi::class)
class WindowFocusLifecycleTest {
    @Test
    fun `the owner follows window focus and is destroyed when it leaves composition`() = runComposeUiTest {
        var focused by mutableStateOf(true)
        var showShell by mutableStateOf(true)
        lateinit var owner: LifecycleOwner
        setContent {
            val windowInfo = object : WindowInfo {
                override val isWindowFocused: Boolean get() = focused
            }
            if (showShell) {
                CompositionLocalProvider(LocalWindowInfo provides windowInfo) {
                    owner = rememberWindowFocusLifecycleOwner()
                }
            }
        }
        waitForIdle()
        assertEquals(Lifecycle.State.RESUMED, owner.lifecycle.currentState)

        runOnIdle { focused = false }
        waitForIdle()
        assertEquals(Lifecycle.State.STARTED, owner.lifecycle.currentState)

        runOnIdle { focused = true }
        waitForIdle()
        assertEquals(Lifecycle.State.RESUMED, owner.lifecycle.currentState)

        runOnIdle { showShell = false }
        waitForIdle()
        assertEquals(Lifecycle.State.DESTROYED, owner.lifecycle.currentState)
    }
}

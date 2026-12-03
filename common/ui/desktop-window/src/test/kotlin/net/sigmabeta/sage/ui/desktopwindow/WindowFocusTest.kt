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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The holder exists before any window, so app-lifetime services can observe it at startup. */
class WindowFocusHolderTest {
    @Test
    fun `a new holder is unfocused until a window reports focus`() {
        assertFalse(WindowFocus().focused.value)
    }

    @Test
    fun `setFocused is reflected in the flow`() {
        val focus = WindowFocus()

        focus.setFocused(true)
        assertTrue(focus.focused.value)

        focus.setFocused(false)
        assertFalse(focus.focused.value)
    }
}

@OptIn(ExperimentalTestApi::class)
class TrackWindowFocusTest {
    @Test
    fun `the holder follows the window and is unfocused once the window leaves composition`() = runComposeUiTest {
        val focus = WindowFocus()
        var windowFocused by mutableStateOf(true)
        var showWindow by mutableStateOf(true)
        setContent {
            val windowInfo = object : WindowInfo {
                override val isWindowFocused: Boolean get() = windowFocused
            }
            if (showWindow) {
                CompositionLocalProvider(LocalWindowInfo provides windowInfo) {
                    focus.TrackWindowFocus()
                }
            }
        }
        waitForIdle()
        assertTrue(focus.focused.value)

        runOnIdle { windowFocused = false }
        waitForIdle()
        assertFalse(focus.focused.value)

        runOnIdle { windowFocused = true }
        waitForIdle()
        assertTrue(focus.focused.value)

        runOnIdle { showWindow = false }
        waitForIdle()
        assertFalse(focus.focused.value)
    }

    @Test
    fun `a lifecycle owner built on the holder follows it`() = runComposeUiTest {
        val focus = WindowFocus()
        var showShell by mutableStateOf(true)
        lateinit var owner: LifecycleOwner
        setContent {
            if (showShell) owner = rememberWindowFocusLifecycleOwner(focus)
        }
        waitForIdle()
        assertEquals(Lifecycle.State.STARTED, owner.lifecycle.currentState)

        runOnIdle { focus.setFocused(true) }
        waitForIdle()
        assertEquals(Lifecycle.State.RESUMED, owner.lifecycle.currentState)

        runOnIdle { focus.setFocused(false) }
        waitForIdle()
        assertEquals(Lifecycle.State.STARTED, owner.lifecycle.currentState)

        runOnIdle { showShell = false }
        waitForIdle()
        assertEquals(Lifecycle.State.DESTROYED, owner.lifecycle.currentState)
    }
}

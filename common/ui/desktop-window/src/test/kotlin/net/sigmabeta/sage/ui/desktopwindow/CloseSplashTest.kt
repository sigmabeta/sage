package net.sigmabeta.sage.ui.desktopwindow

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.v2.runComposeUiTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.awt.GraphicsEnvironment

/** Behaves like Java's: gone once closed, and asking without a display throws. */
private class FakeSplash(override val isHeadless: Boolean = false, private var open: Boolean = true) : SplashPlatform {
    var closed = 0
        private set

    override fun find(): OpenSplash? {
        check(!isHeadless) { "asked for a splash without a display" }
        return if (open) OpenSplash(::close) else null
    }

    private fun close() {
        open = false
        closed++
    }
}

private class FailingSplash(private val failure: RuntimeException) : SplashPlatform {
    override val isHeadless = false

    override fun find(): OpenSplash = OpenSplash { throw failure }
}

class CloseSplashTest {
    @Test
    fun `an open splash is closed, once`() {
        val splash = FakeSplash()

        closeSplash(splash)
        closeSplash(splash)

        assertEquals(1, splash.closed)
    }

    @Test
    fun `without a splash nothing is closed`() {
        val splash = FakeSplash(open = false)

        closeSplash(splash)

        assertEquals(0, splash.closed)
    }

    @Test
    fun `without a display Java is not asked for a splash`() {
        val splash = FakeSplash(isHeadless = true)

        closeSplash(splash)

        assertEquals(0, splash.closed)
    }

    @Test
    fun `a splash that Java closed first, or doesn't support, is no error`() {
        closeSplash(FailingSplash(IllegalStateException("no splash screen available")))
        closeSplash(FailingSplash(UnsupportedOperationException()))
    }
}

@OptIn(ExperimentalTestApi::class)
class CloseSplashCompositionTest {
    @Test
    fun `the splash stays until the content composes, and closes once`() = runComposeUiTest {
        val splash = FakeSplash()
        var showContent by mutableStateOf(false)
        setContent {
            if (showContent) {
                CloseSplash(splash)
                CloseSplash(splash)
            }
        }
        waitForIdle()
        assertEquals(0, splash.closed)

        runOnIdle { showContent = true }
        waitForIdle()
        assertEquals(1, splash.closed)
    }

    @Test
    fun `Java's own splash is left alone on a machine without a display`() = runComposeUiTest {
        assertTrue(GraphicsEnvironment.isHeadless())

        setContent { CloseSplash() }

        waitForIdle()
    }
}

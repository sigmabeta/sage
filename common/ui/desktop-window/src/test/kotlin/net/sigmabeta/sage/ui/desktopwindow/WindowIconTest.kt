package net.sigmabeta.sage.ui.desktopwindow

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.v2.runComposeUiTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

private val FixtureSize = Size(4f, 3f)

class WindowIconTest {
    @Test
    fun `a PNG is decoded at its own size`() {
        assertEquals(FixtureSize, loadWindowIcon("icons/window.png")?.intrinsicSize)
    }

    @Test
    fun `a WebP is decoded at its own size`() {
        assertEquals(FixtureSize, loadWindowIcon("icons/window.webp")?.intrinsicSize)
    }

    @Test
    fun `a missing resource is no icon`() {
        assertNull(loadWindowIcon("icons/missing.png"))
    }

    @Test
    fun `bytes that aren't an image are no icon`() {
        assertNull(loadWindowIcon("icons/not-an-image.png"))
    }

    @Test
    fun `without a context class loader the app's own classpath is read`() {
        val thread = Thread.currentThread()
        val loader = thread.contextClassLoader
        thread.contextClassLoader = null
        try {
            assertEquals(FixtureSize, loadWindowIcon("icons/window.png")?.intrinsicSize)
        } finally {
            thread.contextClassLoader = loader
        }
    }
}

@OptIn(ExperimentalTestApi::class)
class RememberWindowIconTest {
    @Test
    fun `the icon is kept between compositions, and loaded again for another resource`() = runComposeUiTest {
        var resource by mutableStateOf("icons/window.png")
        var compositions by mutableStateOf(0)
        val icons = mutableListOf<Painter?>()
        setContent {
            compositions
            icons += rememberWindowIcon(resource)
        }
        waitForIdle()

        runOnIdle { compositions++ }
        waitForIdle()
        assertEquals(2, icons.size)
        assertEquals(FixtureSize, icons.first()?.intrinsicSize)
        assertSame(icons.first(), icons.last())

        runOnIdle { resource = "icons/missing.png" }
        waitForIdle()
        assertNull(icons.last())
    }
}

package net.sigmabeta.sage.ui.desktopwindow

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.WindowState
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import net.sigmabeta.sage.storage.common.Storage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

private val DEFAULT = DpSize(1000.dp, 800.dp)

/** An in-memory [Storage] whose ints are visible at once, like the desktop file backend's. */
private class FakeStorage(initial: Map<String, Int> = emptyMap()) : Storage {
    val ints = initial.toMutableMap()
    val writes = mutableListOf<Pair<String, Int>>()
    private val flows = mutableMapOf<String, MutableStateFlow<Int?>>()

    private fun flowFor(key: String) = flows.getOrPut(key) { MutableStateFlow(ints[key]) }

    override fun saveString(key: String, value: String) = Unit

    override fun savedStringFlow(key: String): Flow<String?> = MutableStateFlow(null)

    override fun saveInt(key: String, value: Int) {
        ints[key] = value
        writes += key to value
        flowFor(key).value = value
    }

    override fun savedIntFlow(key: String): Flow<Int?> = flowFor(key)
}

/**
 * The window reopens at the size it was closed with, and only that: the position stays the
 * platform's business.
 */
class WindowStateRestoreTest {
    @Test
    fun `nothing stored opens at the default size and the platform position`() {
        val state = windowStateFor(width = null, height = null, defaultSize = DEFAULT)

        assertEquals(DEFAULT, state.size)
        assertEquals(WindowPosition.PlatformDefault, state.position)
    }

    @Test
    fun `a stored size is restored`() {
        val state = windowStateFor(width = 1280, height = 720, defaultSize = DEFAULT)

        assertEquals(DpSize(1280.dp, 720.dp), state.size)
        assertEquals(WindowPosition.PlatformDefault, state.position)
    }

    @Test
    fun `an unusable stored size falls back to the default`() {
        val table = listOf(
            null to 720,
            1280 to null,
            0 to 720,
            1280 to 0,
            -1280 to -720,
            -1 to 720,
            1280 to -1,
            0 to 0,
        )

        for ((width, height) in table) {
            assertEquals(
                "width=$width height=$height",
                DEFAULT,
                windowStateFor(width, height, DEFAULT).size,
            )
        }
    }

    @Test
    fun `the smallest usable size is one dp each way`() {
        assertEquals(DpSize(1.dp, 1.dp), windowStateFor(1, 1, DEFAULT).size)
    }

    @Test
    fun `restoring reads the sizes from the given keys`() {
        val storage = FakeStorage(mapOf("win.w" to 640, "win.h" to 480, "window.width" to 1, "window.height" to 1))

        val state = restoredWindowState(storage, DEFAULT, WindowSizeKeys(width = "win.w", height = "win.h"))

        assertEquals(DpSize(640.dp, 480.dp), state.size)
    }

    @Test
    fun `the default keys are the ones existing apps stored under`() {
        val storage = FakeStorage(mapOf("window.width" to 900, "window.height" to 700))

        assertEquals(DpSize(900.dp, 700.dp), restoredWindowState(storage, DEFAULT).size)
    }
}

class PersistableSizeTest {
    @Test
    fun `only a floating, un-minimized window is persisted`() {
        val table = listOf(
            Triple(WindowPlacement.Floating, false, true),
            Triple(WindowPlacement.Floating, true, false),
            Triple(WindowPlacement.Maximized, false, false),
            Triple(WindowPlacement.Maximized, true, false),
            Triple(WindowPlacement.Fullscreen, false, false),
            Triple(WindowPlacement.Fullscreen, true, false),
        )

        for ((placement, isMinimized, expected) in table) {
            val state = WindowState(
                placement = placement,
                isMinimized = isMinimized,
                size = DpSize(900.dp, 700.dp),
            )

            val size = state.persistableSize()

            if (expected) {
                assertEquals(DpSize(900.dp, 700.dp), size)
            } else {
                assertNull("$placement with isMinimized=$isMinimized must not be persisted", size)
            }
        }
    }

    @Test
    fun `a window whose size is not known yet is not persisted`() {
        assertNull(WindowState(size = DpSize.Unspecified).persistableSize())
    }

    @Test
    fun `a size of zero or less in either dimension is not persisted`() {
        val table = listOf(
            DpSize(0.dp, 700.dp),
            DpSize(900.dp, 0.dp),
            DpSize(0.dp, 0.dp),
            DpSize((-5).dp, 700.dp),
            DpSize(900.dp, (-5).dp),
            DpSize(0.4.dp, 700.dp),
            DpSize(900.dp, 0.4.dp),
        )

        for (size in table) {
            assertNull("$size must not be persisted", WindowState(size = size).persistableSize())
        }
    }
}

@OptIn(ExperimentalTestApi::class, ExperimentalComposeUiApi::class)
class RememberPersistedWindowStateTest {
    private fun androidx.compose.ui.test.ComposeUiTest.stateFor(storage: Storage): WindowState {
        lateinit var state: WindowState
        setContent { state = rememberPersistedWindowState(storage, DEFAULT) }
        waitForIdle()
        return state
    }

    /** A fresh window is floating at its default size, which is saved once it has held still. */
    private fun androidx.compose.ui.test.ComposeUiTest.settled(storage: FakeStorage): WindowState {
        val state = stateFor(storage)
        mainClock.advanceTimeBy(1000)
        assertEquals(listOf("window.width" to 1000, "window.height" to 800), storage.writes)
        storage.writes.clear()
        return state
    }

    /** Mutates window state the way the platform does, then lets the snapshot observers see it. */
    private fun androidx.compose.ui.test.ComposeUiTest.change(block: () -> Unit) {
        runOnIdle(block)
        waitForIdle()
    }

    @Test
    fun `a resize is saved once, when the drag settles, as whole dp`() = runComposeUiTest {
        val storage = FakeStorage()
        val state = stateFor(storage)

        change { state.size = DpSize(900.dp, 700.dp) }
        mainClock.advanceTimeBy(200)
        change { state.size = DpSize(1100.4.dp, 650.6.dp) }
        mainClock.advanceTimeBy(1000)

        assertEquals(listOf("window.width" to 1100, "window.height" to 651), storage.writes)
    }

    @Test
    fun `a value saved by the window reads back as the size it was saved at`() = runComposeUiTest {
        val storage = FakeStorage()
        val state = stateFor(storage)
        change { state.size = DpSize(1234.dp, 567.dp) }
        mainClock.advanceTimeBy(1000)

        assertEquals(DpSize(1234.dp, 567.dp), restoredWindowState(storage, DEFAULT).size)
    }

    @Test
    fun `a maximized window leaves the last floating size in storage`() = runComposeUiTest {
        val storage = FakeStorage()
        val state = stateFor(storage)
        change { state.size = DpSize(900.dp, 700.dp) }
        mainClock.advanceTimeBy(1000)

        change { state.placement = WindowPlacement.Maximized }
        change { state.size = DpSize(1920.dp, 1080.dp) }
        mainClock.advanceTimeBy(1000)

        assertEquals(900, storage.ints["window.width"])
        assertEquals(700, storage.ints["window.height"])
    }

    @Test
    fun `fullscreen and minimized windows are not saved`() = runComposeUiTest {
        val storage = FakeStorage()
        val state = settled(storage)

        change { state.placement = WindowPlacement.Fullscreen }
        change { state.size = DpSize(1920.dp, 1080.dp) }
        mainClock.advanceTimeBy(1000)
        change { state.isMinimized = true }
        change { state.placement = WindowPlacement.Floating }
        change { state.size = DpSize(160.dp, 28.dp) }
        mainClock.advanceTimeBy(1000)

        assertEquals(emptyList<Pair<String, Int>>(), storage.writes)
    }

    @Test
    fun `a size of zero is not saved`() = runComposeUiTest {
        val storage = FakeStorage()
        val state = settled(storage)
        change { state.size = DpSize(0.dp, 0.dp) }
        mainClock.advanceTimeBy(1000)

        assertEquals(emptyList<Pair<String, Int>>(), storage.writes)
    }

    @Test
    fun `sizes are saved under the keys given`() = runComposeUiTest {
        val storage = FakeStorage()
        lateinit var state: WindowState
        setContent {
            state = rememberPersistedWindowState(storage, DEFAULT, WindowSizeKeys("w", "h"))
        }

        change { state.size = DpSize(800.dp, 600.dp) }
        mainClock.advanceTimeBy(1000)

        assertEquals(mapOf("w" to 800, "h" to 600), storage.ints)
    }
}

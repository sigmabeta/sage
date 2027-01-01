package net.sigmabeta.sage.ui.viewer

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.appcomm.SageEvent
import net.sigmabeta.sage.ui.pagestrip.TurnDirection
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** The viewer keeps the screen on with its own token, and only while it is shown. */
class ViewerScreenOnTest {
    @Test
    fun `the lock is taken on Resume when the setting loaded before it`() = viewerTest {
        val viewer = viewer(keepScreenOn = flowOf(true))
        pass(0)
        assertEquals(true, viewer.state.value.keepScreenOn)
        assertFalse(lock.isOn, "a viewer that is not resumed took the lock")

        viewer.handleAction(SageAction.Resume)
        assertTrue(lock.isOn)
        assertEquals(1, lock.keeps)
    }

    @Test
    fun `the lock is taken when the setting loads after Resume`() = viewerTest {
        val setting = MutableSharedFlow<Boolean>(replay = 1)
        val viewer = resumed(keepScreenOn = setting)
        pass(0)
        assertNull(viewer.state.value.keepScreenOn)
        assertFalse(lock.isOn)

        setting.tryEmit(true)
        pass(0)
        assertTrue(lock.isOn)
        assertEquals(1, lock.keeps)
    }

    @Test
    fun `turning the setting off releases the lock`() = viewerTest {
        val setting = MutableStateFlow(true)
        val viewer = resumed(keepScreenOn = setting)
        pass(0)
        assertTrue(lock.isOn)

        setting.value = false
        pass(0)
        assertFalse(lock.isOn)
        viewer.handleAction(ViewerAction.ScreenTapped)
        assertFalse(lock.isOn, "a tap took the lock with the setting off")
    }

    @Test
    fun `leaving the foreground releases the lock and coming back takes it again`() = viewerTest {
        val viewer = resumed(keepScreenOn = flowOf(true))
        pass(0)
        viewer.handleAction(SageAction.Pause)
        assertFalse(lock.isOn)
        viewer.handleAction(SageAction.Resume)
        assertTrue(lock.isOn)
    }

    @Test
    fun `closing the viewer releases the lock`() = viewerTest {
        val viewer = resumed(keepScreenOn = flowOf(true))
        pass(0)
        viewer.close()
        assertFalse(lock.isOn)
    }

    @Test
    fun `everything the reader does asks for the lock again`() = viewerTest {
        val viewer = resumed(keepScreenOn = flowOf(true))
        pass(0)
        val actions = listOf(
            ViewerAction.ScreenTapped,
            ViewerAction.TurnButtonTapped(TurnDirection.FORWARD),
            ViewerAction.TurnKeyPressed(TurnDirection.BACKWARD),
            ViewerAction.StripMoved,
            ViewerAction.ZoomChanged(isZoomed = true),
            ViewerAction.ZoomChanged(isZoomed = false),
        )
        actions.forEach { action ->
            val before = lock.keeps
            viewer.handleAction(action)
            assertEquals(before + 1, lock.keeps, "$action did not restart the screen-on timer")
        }
    }

    @Test
    fun `what the reader does while the viewer is closing does not take the lock`() = viewerTest {
        val viewer = resumed(keepScreenOn = flowOf(true))
        pass(0)
        bus.sendEvent(SageEvent.NavigateSuccessTo("home"))
        assertFalse(lock.isOn)
        val before = lock.keeps

        viewer.handleAction(ViewerAction.ScreenTapped)
        viewer.handleAction(ViewerAction.TurnButtonTapped(TurnDirection.BACKWARD))
        assertEquals(before, lock.keeps)
        assertFalse(lock.isOn)
    }

    @Test
    fun `closing one viewer after another opened leaves the other its lock`() = viewerTest {
        val a = resumed(route = "viewer/a", keepScreenOn = flowOf(true))
        pass(0)
        val b = resumed(route = "viewer/b", keepScreenOn = flowOf(true))
        pass(0)
        val ownerB = assertNotNull(lock.owner)

        a.handleAction(SageAction.Pause)
        a.close()
        assertSame(ownerB, lock.owner, "A switched off B's lock")

        b.handleAction(SageAction.Pause)
        assertNull(lock.owner)
    }
}

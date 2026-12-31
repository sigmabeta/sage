package net.sigmabeta.sage.ui.viewer

import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.ui.pagestrip.TurnDirection
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds

/** When the Turn buttons fade and come back. */
class ViewerButtonsTest {
    private val ViewerControls.buttonsVisible get() = state.value.buttonsVisible

    @Test
    fun `the buttons fade a second after the bars hide`() = viewerTest {
        val viewer = resumed()
        pass(2_499)
        assertTrue(viewer.buttonsVisible, "the buttons faded early")
        pass(2)
        assertFalse(viewer.buttonsVisible, "the buttons never faded")
    }

    @Test
    fun `every way of Turning shows the buttons for another second`() {
        val turns = TurnDirection.entries.flatMap {
            listOf(ViewerAction.TurnButtonTapped(it), ViewerAction.TurnKeyPressed(it))
        }
        turns.forEach { turn ->
            viewerTest {
                val viewer = resumed()
                pass(5_000)
                assertFalse(viewer.buttonsVisible)
                viewer.handleAction(turn)
                assertTrue(viewer.buttonsVisible, "$turn did not show the buttons")
                pass(900)
                viewer.handleAction(turn)
                pass(999)
                assertTrue(viewer.buttonsVisible, "$turn did not restart the timer")
                pass(2)
                assertFalse(viewer.buttonsVisible)
                assertFalse(bars.visible.value, "$turn showed the bars")
            }
        }
    }

    @Test
    fun `a tap shows the buttons along with the bars`() = viewerTest {
        val viewer = resumed()
        pass(5_000)
        viewer.handleAction(ViewerAction.ScreenTapped)
        assertTrue(viewer.buttonsVisible)
        pass(2_499)
        assertTrue(viewer.buttonsVisible)
        pass(2)
        assertFalse(viewer.buttonsVisible)
    }

    @Test
    fun `zooming is reported and zooming back out shows the buttons for a second`() = viewerTest {
        val viewer = resumed()
        pass(5_000)
        viewer.handleAction(ViewerAction.ZoomChanged(isZoomed = true))
        assertTrue(viewer.state.value.isZoomed)
        assertFalse(viewer.buttonsVisible)

        viewer.handleAction(ViewerAction.ZoomChanged(isZoomed = false))
        assertFalse(viewer.state.value.isZoomed)
        assertTrue(viewer.buttonsVisible)
        pass(1_001)
        assertFalse(viewer.buttonsVisible)
    }

    @Test
    fun `an app can change how long the buttons stay`() = viewerTest {
        val viewer = viewer(timings = ViewerTimings(buttonsShown = 40.milliseconds))
        viewer.handleAction(SageAction.Resume)
        viewer.handleAction(ViewerAction.TurnButtonTapped(TurnDirection.FORWARD))
        pass(39)
        assertTrue(viewer.buttonsVisible)
        pass(2)
        assertFalse(viewer.buttonsVisible)
    }
}

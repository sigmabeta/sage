package net.sigmabeta.sage.ui.viewer

import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.appcomm.SageEvent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds

/** When the app's bars hide and come back. */
class ViewerBarsTest {
    @Test
    fun `the bars hide a second and a half after the viewer opens`() = viewerTest {
        resumed()
        pass(1_499)
        assertTrue(bars.visible.value, "the bars hid early")
        pass(2)
        assertFalse(bars.visible.value, "the bars never hid")
    }

    @Test
    fun `an app can change how long the bars stay`() = viewerTest {
        viewer(timings = ViewerTimings(barsShown = 60.milliseconds)).handleAction(SageAction.Resume)
        pass(59)
        assertTrue(bars.visible.value)
        pass(2)
        assertFalse(bars.visible.value)
    }

    @Test
    fun `a tap brings the bars back for another second and a half`() = viewerTest {
        val viewer = resumed()
        pass(5_000)
        viewer.handleAction(ViewerAction.ScreenTapped)
        assertTrue(bars.visible.value, "the tap did not show the bars")
        pass(1_499)
        assertTrue(bars.visible.value)
        pass(2)
        assertFalse(bars.visible.value)
    }

    @Test
    fun `a tap while the bars are shown neither hides nor holds them`() = viewerTest {
        val viewer = resumed()
        pass(1_000)
        viewer.handleAction(ViewerAction.ScreenTapped)
        assertTrue(bars.visible.value)
        pass(501)
        assertFalse(bars.visible.value)
    }

    @Test
    fun `a viewer whose route has closed leaves the bars alone`() = viewerTest {
        val viewer = resumed()
        pass(1_400)
        bus.sendEvent(SageEvent.NavigateSuccessTo("home"))
        assertFalse(viewer.isShown)
        // The screen underneath shows the bars again.
        viewer.handleEvent(SageEvent.SystemBarsBecameShown)
        pass(5_000)
        assertTrue(bars.visible.value, "the closed viewer hid the bars")
    }

    @Test
    fun `the bars still hide when the shell reports the viewer's own route`() = viewerTest {
        val viewer = resumed()
        bus.sendEvent(SageEvent.NavigateSuccessTo(ViewerFixture.VIEWER))
        assertTrue(viewer.isShown)
        pass(1_501)
        assertFalse(bars.visible.value)
    }

    @Test
    fun `the timer starts over when the viewer's route comes back on top`() = viewerTest {
        resumed()
        pass(1_400)
        bus.sendEvent(SageEvent.NavigateSuccessTo("home"))
        bus.sendEvent(SageEvent.NavigateSuccessTo(ViewerFixture.VIEWER))
        pass(1_499)
        assertTrue(bars.visible.value)
        pass(2)
        assertFalse(bars.visible.value)
    }

    @Test
    fun `leaving the foreground stops the timer and coming back starts it over`() = viewerTest {
        val viewer = resumed()
        pass(1_400)
        viewer.handleAction(SageAction.Pause)
        pass(5_000)
        assertTrue(bars.visible.value, "a paused viewer hid the bars")
        viewer.handleAction(SageAction.Resume)
        pass(1_499)
        assertTrue(bars.visible.value)
        pass(2)
        assertFalse(bars.visible.value)
    }

    @Test
    fun `a closed viewer hides nothing`() = viewerTest {
        val viewer = resumed()
        viewer.close()
        pass(5_000)
        assertTrue(bars.visible.value)
    }

    @Test
    fun `leaving the viewer with the bars hidden brings them back for good`() = viewerTest {
        resumed()
        pass(5_000)
        assertFalse(bars.visible.value)
        bus.sendEvent(SageEvent.NavigateSuccessTo("home"))
        assertTrue(bars.visible.value)
        pass(5_000)
        assertTrue(bars.visible.value, "the closed viewer hid the bars again")
    }

    @Test
    fun `the bars report each change once`() = viewerTest {
        bus.sendEvent(SageEvent.ShowUiChrome)
        bus.sendEvent(SageEvent.HideUiChrome)
        bus.sendEvent(SageEvent.HideUiChrome)
        bus.sendEvent(SageEvent.ShowUiChrome)
        assertEquals(
            listOf<SageEvent>(SageEvent.SystemBarsBecameHidden, SageEvent.SystemBarsBecameShown),
            bus.sent.filter { it is SageEvent.SystemBarsBecameHidden || it is SageEvent.SystemBarsBecameShown },
        )
    }
}

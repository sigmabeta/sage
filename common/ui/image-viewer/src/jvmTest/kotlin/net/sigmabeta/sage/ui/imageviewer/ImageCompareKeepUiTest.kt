@file:OptIn(ExperimentalTestApi::class)

package net.sigmabeta.sage.ui.imageviewer

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.IntSize
import kotlinx.collections.immutable.persistentListOf
import net.sigmabeta.sage.appcomm.SageAction
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** What Back, another window size, a restore and a second visit do to what the reader chose. */
class ImageCompareKeepUiTest {
    /** Goes to "c", shows its old version with the highlight, zooms in and pans. */
    private fun CompareScene.choose() {
        press(Key.DirectionRight)
        awaitShown()
        press(Key.Spacebar)
        press(Key.H)
        press(Key.Z)
        dragSlowly(Offset(-360f, -90f), start = Offset(390f, 196f))
        assertAt(4f, Offset(-360f, -90f))
        assertChosen()
    }

    private fun CompareScene.assertChosen() {
        assertCurrent("c")
        assertEquals(CompareShow.BEFORE, state.show)
        assertTrue(state.isHighlightOn)
        assertEquals(4f, scale, absoluteTolerance = 0.001f)
    }

    /** The image's point in the middle of the stage. */
    private fun CompareScene.middle(): Offset = ui.runOnIdle {
        val size = checkNotNull(state.stage).size
        val item = checkNotNull(state.currentItem)
        val scale = state.viewOf(item).scaleOf(state.zoomOf(item))
        (Offset(size.width / 2f, size.height / 2f) - state.offsetOf(item)) / scale
    }

    private fun assertNear(expected: Offset, actual: Offset) =
        assertTrue((expected - actual).getDistance() < 0.1f, "expected $expected, was $actual")

    @Test
    fun `back is sent once by the key and by the top bar, and leaves fullscreen first`() = runCompareTest {
        open()
        assertEquals(listOf("request"), host.calls)
        press(Key.Escape)
        assertEquals(1, sent<SageAction.DeviceBack>().size)
        assertEquals(listOf("request", "exit"), host.calls)
        ui.onNodeWithContentDescription("Back").performClick()
        settle()
        assertEquals(2, sent<SageAction.DeviceBack>().size)
        assertEquals(2, actions.size)
    }

    @Test
    fun `leaving fullscreen by the browser's means is back`() = runCompareTest {
        open()
        ui.runOnIdle { host.leave() }
        assertEquals(1, sent<SageAction.DeviceBack>().size)
    }

    @Test
    fun `leaving fullscreen with a menu open closes only the menu`() = runCompareTest {
        pickers = persistentListOf(pagePicker())
        open()
        awaitShown()
        openPickerByPointer("Page")
        menu().assertExists()
        ui.runOnIdle { host.leave() }
        settle()
        menu().assertDoesNotExist()
        assertEquals(emptyList(), sent<SageAction.DeviceBack>())
    }

    @Test
    fun `back changes nothing that was chosen`() = runCompareTest {
        open()
        choose()
        press(Key.Escape)
        assertChosen()
        assertAt(4f, Offset(-360f, -90f))
    }

    @Test
    fun `a resize across 840 dp and back is the same place`() = runCompareTest {
        open()
        choose()
        val middle = middle()
        windowSize = IntSize(900, HEIGHT)
        settle()
        assertEquals(900f, state.stage?.size?.width)
        assertChosen()
        assertNear(middle, middle())
        windowSize = IntSize(WIDTH, HEIGHT)
        settle()
        assertChosen()
        assertAt(4f, Offset(-360f, -90f))
    }

    @Test
    fun `a resize from a wide window to a narrow one and back is the same place`() = runCompareTest {
        windowSize = IntSize(900, HEIGHT)
        open()
        press(Key.DirectionRight)
        awaitShown()
        press(Key.Spacebar)
        press(Key.H)
        press(Key.Z)
        press(Key.Z)
        assertChosen()
        val middle = middle()
        val place = offset
        windowSize = IntSize(WIDTH, HEIGHT)
        settle()
        assertChosen()
        assertNear(middle, middle())
        windowSize = IntSize(900, HEIGHT)
        settle()
        assertChosen()
        assertAt(4f, place)
    }

    @Test
    fun `fit stays fit in another window`() = runCompareTest {
        open()
        windowSize = IntSize(300, HEIGHT)
        settle()
        assertFalse(state.isZoomed)
        assertEquals(284f / FIT_WIDTH, scale, absoluteTolerance = 0.001f)
        assertEquals(8f, offset.x)
    }

    @Test
    fun `a restore is the same place`() = runCompareTest {
        open()
        choose()
        actions.clear()
        saveAndRestore()
        assertChosen()
        assertAt(4f, Offset(-360f, -90f))
        assertEquals(emptyList(), sent<ImageCompareAction>(), "nothing was chosen anew")
    }

    @Test
    fun `a restore before the items have come keeps the place for them`() = runCompareTest {
        open()
        choose()
        items = emptyList()
        settle()
        saveAndRestore()
        items = THREE_COMPARISONS
        settle()
        assertChosen()
        assertAt(4f, Offset(-360f, -90f))
    }

    @Test
    fun `a restore goes back from both to the version shown last`() = runCompareTest {
        open()
        press(Key.Spacebar)
        press(Key.B)
        saveAndRestore()
        assertEquals(CompareShow.BOTH, state.show)
        press(Key.B)
        assertEquals(CompareShow.BEFORE, state.show)
    }

    @Test
    fun `a restore in the middle of a zoom is where it was going`() = runCompareTest {
        open()
        awaitShown()
        ui.mainClock.autoAdvance = false
        ui.runOnIdle { state.zoomToChange() }
        ui.mainClock.advanceTimeBy(60)
        saveAndRestore()
        assertAt(4f, Offset.Zero)
    }

    @Test
    fun `a second visit to another comparison starts anew`() = runCompareTest {
        open()
        choose()
        close()
        open(start = "a")
        assertCurrent("a")
        assertEquals(CompareShow.AFTER, state.show)
        assertFalse(state.isHighlightOn)
        assertAt(1f, Offset(8f, 8f))
    }

    @Test
    fun `an open menu closes across a resize in both directions, keeping what was chosen`() =
        runCompareTest {
            pickers = persistentListOf(sizePicker(selectedId = "large"))
            open()
            choose()
            openPickerByPointer("Size")
            menu().assertExists()
            resize(900)
            menu().assertDoesNotExist()
            assertChosen()
            openPickerByPointer("Size")
            menu().assertExists()
            resize(WIDTH)
            menu().assertDoesNotExist()
            assertChosen()
            assertAt(4f, Offset(-360f, -90f))
        }

    @Test
    fun `a restore with an open menu closes it and keeps what was chosen`() = runCompareTest {
        pickers = persistentListOf(sizePicker(selectedId = "large"))
        open()
        choose()
        actions.clear()
        openPickerByPointer("Size")
        menu().assertExists()
        saveAndRestore()
        menu().assertDoesNotExist()
        assertChosen()
        assertAt(4f, Offset(-360f, -90f))
        assertEquals(emptyList(), sent<ImageCompareAction>(), "restoring chose nothing")
    }

    @Test
    fun `the controls are at the side of a low window`() = runCompareTest {
        windowSize = IntSize(900, 411)
        open()
        assertEquals(Offset(540f, 347f), state.stage?.size?.let { Offset(it.width, it.height) })
    }

    @Test
    fun `large text takes its room from the image`() = runCompareTest {
        open()
        assertEquals(STAGE_HEIGHT.toFloat(), state.stage?.size?.height)
        fontScale = 2f
        settle()
        assertTrue(checkNotNull(state.stage).size.height < STAGE_HEIGHT)
        press(Key.B)
        val item = checkNotNull(state.currentItem)
        assertEquals(64f, state.panesOf(item).first().area.top, "the names grow too")
    }
}

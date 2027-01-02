@file:OptIn(ExperimentalTestApi::class)

package net.sigmabeta.sage.ui.imageviewer

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.unit.IntSize
import kotlinx.collections.immutable.persistentListOf
import net.sigmabeta.sage.appcomm.SageAction
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The keys in a picker's menu. Every press acts once, wherever its repeats and its release end up. */
class ImageCompareMenuKeysUiTest {
    private val chooseKeys = listOf(Key.Enter, Key.Spacebar)
    private val closeKeys = listOf(Key.Escape, Key.Back)

    private fun CompareScene.openWithPicker() {
        pickers = persistentListOf(pagePicker())
        open()
        awaitShown()
        actions.clear()
    }

    private fun CompareScene.chosen() = sent<ImageCompareAction.PickerSelected>().map { it.optionId }

    private fun CompareScene.leaves() = sent<SageAction.DeviceBack>().size

    /** As when another window takes the focus: the release of whatever is down never comes. */
    private fun CompareScene.loseWindowFocus() {
        isWindowFocused = false
        settle()
        isWindowFocused = true
        settle()
    }

    @Test
    fun `a key opens, an arrow moves and the same key chooses, however quick the presses`() = runCompareTest {
        openWithPicker()
        for (key in chooseKeys) {
            for (isQuick in listOf(false, true)) {
                actions.clear()
                picker("Page").requestFocus()
                keyboard.press(key, isQuick)
                menu().assertExists()
                keyboard.press(Key.DirectionDown, isQuick)
                keyboard.press(key, isQuick)
                menu().assertDoesNotExist()
                assertEquals(listOf("profile"), chosen(), "$key, quick: $isQuick")
            }
        }
    }

    @Test
    fun `a key opens the menu again right after Escape closed it`() = runCompareTest {
        openWithPicker()
        for (key in chooseKeys) {
            picker("Page").requestFocus()
            keyboard.press(key)
            menu().assertExists()
            keyboard.press(Key.Escape)
            menu().assertDoesNotExist()
            picker("Page").assertIsFocused()
            keyboard.press(key)
            menu().assertExists()
            keyboard.press(Key.Escape)
            menu().assertDoesNotExist()
        }
        assertEquals(0, leaves())
    }

    @Test
    fun `the key that chose opens the picker's menu again with its next press`() = runCompareTest {
        openWithPicker()
        for (key in chooseKeys) {
            actions.clear()
            openPickerByKey("Page", key)
            keyboard.press(Key.DirectionDown)
            keyboard.press(key)
            assertEquals(listOf("profile"), chosen())
            picker("Page").assertIsFocused()
            keyboard.press(key)
            menu().assertExists()
            keyboard.press(Key.Escape)
        }
    }

    @Test
    fun `after a menu opened by the mouse, the key that chose acts on the image with its next press`() =
        runCompareTest {
            openWithPicker()
            openPickerByPointer("Page")
            keyboard.press(Key.DirectionDown)
            keyboard.press(Key.Spacebar)
            assertEquals(listOf("profile"), chosen())
            stage.assertIsFocused()
            assertEquals(CompareShow.AFTER, state.shown)
            keyboard.press(Key.Spacebar)
            assertEquals(CompareShow.BEFORE, state.shown)

            openPickerByPointer("Page")
            keyboard.press(Key.DirectionDown)
            keyboard.press(Key.Enter)
            assertEquals(listOf("profile", "profile"), chosen())
            picker("Page").requestFocus()
            keyboard.press(Key.Enter)
            menu().assertExists()
        }

    @Test
    fun `holding the key that opens leaves the menu open and chooses nothing`() = runCompareTest {
        openWithPicker()
        for (key in chooseKeys) {
            actions.clear()
            picker("Page").requestFocus()
            keyboard.hold(key)
            menu().assertExists()
            assertEquals(emptyList(), chosen(), "held $key")
            keyboard.press(Key.DirectionDown)
            keyboard.press(key)
            assertEquals(listOf("profile"), chosen(), "the next $key")
            menu().assertDoesNotExist()
        }
    }

    @Test
    fun `holding the key that chooses does it once, and neither opens the menu again nor flips`() = runCompareTest {
        openWithPicker()
        for (key in chooseKeys) {
            for (isByPointer in listOf(false, true)) {
                actions.clear()
                if (isByPointer) openPickerByPointer("Page") else openPickerByKey("Page", key)
                keyboard.press(Key.DirectionDown)
                keyboard.hold(key)
                menu().assertDoesNotExist()
                assertEquals(listOf("profile"), chosen(), "held $key")
                assertEquals(CompareShow.AFTER, state.shown, "held $key")
                if (isByPointer) picker("Page").requestFocus()
                keyboard.press(key)
                menu().assertExists()
                keyboard.press(Key.Escape)
            }
        }
    }

    @Test
    fun `holding the key that closes does not leave, and its next press leaves once`() = runCompareTest {
        openWithPicker()
        for (key in closeKeys) {
            for (isByPointer in listOf(false, true)) {
                actions.clear()
                if (isByPointer) openPickerByPointer("Page") else openPickerByKey("Page")
                keyboard.hold(key)
                menu().assertDoesNotExist()
                assertEquals(0, leaves(), "held $key")
                keyboard.press(key)
                assertEquals(1, leaves(), "the next $key")
            }
        }
    }

    @Test
    fun `a press works after the release of the last one was lost to another window`() = runCompareTest {
        openWithPicker()
        for (key in chooseKeys) {
            actions.clear()
            picker("Page").requestFocus()
            keyboard.down(key)
            loseWindowFocus()
            keyboard.press(Key.DirectionDown)
            keyboard.down(key)
            loseWindowFocus()
            assertEquals(listOf("profile"), chosen(), "after opening with $key")
            picker("Page").assertIsFocused()
            keyboard.press(key)
            menu().assertExists()
            keyboard.down(Key.Escape)
            loseWindowFocus()
            menu().assertDoesNotExist()
            keyboard.press(Key.Escape)
            assertEquals(1, leaves(), "after closing with Escape")
        }
    }

    @Test
    fun `repeats that go on after another window had the focus still do nothing`() = runCompareTest {
        openWithPicker()
        openPickerByPointer("Page")
        keyboard.down(Key.Escape)
        loseWindowFocus()
        keyboard.repeat(Key.Escape)
        keyboard.up(Key.Escape)
        settle()
        assertEquals(0, leaves())
        keyboard.press(Key.Escape)
        assertEquals(1, leaves())
    }

    @Test
    fun `a key whose release went to a menu flips again with its next press`() = runCompareTest {
        openWithPicker()
        keyboard.down(Key.Spacebar)
        assertEquals(CompareShow.BEFORE, state.shown)
        openPickerByPointer("Page")
        keyboard.up(Key.Spacebar)
        keyboard.press(Key.Escape)
        keyboard.press(Key.Spacebar)
        assertEquals(CompareShow.AFTER, state.shown)
    }

    @Test
    fun `closing a menu does not finish an Escape that the image had seen go down`() = runCompareTest {
        openWithPicker()
        keyboard.down(Key.Escape)
        openPickerByPointer("Page")
        keyboard.up(Key.Escape)
        keyboard.press(Key.Escape)
        menu().assertDoesNotExist()
        assertEquals(0, leaves())
        keyboard.press(Key.Escape)
        assertEquals(1, leaves())
    }

    @Test
    fun `a menu closed by the mouse while the key that opened it is held stays closed`() = runCompareTest {
        openWithPicker()
        val ways = listOf<() -> Unit>(
            { ui.onNodeWithText("Profile page").performMouseInput { click() } },
            { menu().performMouseInput { click(Offset(300f, 100f)) } },
        )
        for (close in ways) {
            picker("Page").requestFocus()
            keyboard.down(Key.Enter)
            settle()
            menu().assertExists()
            close()
            settle()
            menu().assertDoesNotExist()
            keyboard.repeat(Key.Enter)
            menu().assertDoesNotExist()
            picker("Page").assertIsFocused()
            keyboard.up(Key.Enter)
            keyboard.press(Key.Enter)
            menu().assertExists()
            keyboard.press(Key.Escape)
        }
    }

    @Test
    fun `after a menu closes by a choice or outside, a later Escape leaves exactly once`() = runCompareTest {
        pickers = persistentListOf(pagePicker())
        open()
        awaitShown()
        openPickerByPointer("Page")
        ui.onNodeWithText("Profile page").performMouseInput { click() }
        settle()
        menu().assertDoesNotExist()
        actions.clear()
        press(Key.Escape)
        assertEquals(1, sent<SageAction.DeviceBack>().size)
        assertTrue(sent<SageAction.DeviceBack>().size == 1)
    }

    @Test
    fun `arrow keys and Home and End move focus in an open menu and stop at the ends`() = runCompareTest {
        windowSize = IntSize(411, 768)
        pickers = persistentListOf(manyPagePicker(selectedId = "p1"))
        open()
        awaitShown()
        openPickerByPointer("Page")
        menu().assertExists()
        settle()
        ui.onNodeWithText("Page 1").assertIsFocused()
        pressInMenu(Key.DirectionDown)
        ui.onNodeWithText("Page 2").assertIsFocused()
        pressInMenu(Key.DirectionUp)
        ui.onNodeWithText("Page 1").assertIsFocused()
        pressInMenu(Key.DirectionUp)
        ui.onNodeWithText("Page 1").assertIsFocused()
        pressInMenu(Key.MoveEnd)
        ui.onNodeWithText("Page 22").assertIsFocused()
        val menuBounds = menu().rootBounds()
        val last = ui.onNodeWithText("Page 22").rootBounds()
        assertTrue(
            last.top >= menuBounds.top - 1f && last.bottom <= menuBounds.bottom + 1f,
            "last option $last not within $menuBounds",
        )
        pressInMenu(Key.DirectionDown)
        ui.onNodeWithText("Page 22").assertIsFocused()
        pressInMenu(Key.MoveHome)
        ui.onNodeWithText("Page 1").assertIsFocused()
        val first = ui.onNodeWithText("Page 1").rootBounds()
        assertTrue(
            first.top >= menuBounds.top - 1f && first.bottom <= menuBounds.bottom + 1f,
            "first option $first not within $menuBounds",
        )
        pressInMenu(Key.DirectionDown)
        pressInMenu(Key.Enter)
        menu().assertDoesNotExist()
        assertEquals(listOf("p2"), sent<ImageCompareAction.PickerSelected>().map { it.optionId })
    }

    private fun CompareScene.openLongMenu() {
        windowSize = IntSize(411, 768)
        pickers = persistentListOf(manyPagePicker(selectedId = "p3"))
        open()
        awaitShown()
        openPickerByPointer("Page")
    }

    /** What is cut off is missing from the bounds, not from the size. */
    private fun CompareScene.assertWhole(option: Int, message: String) {
        val node = ui.onNodeWithText("Page $option").assertIsFocused().fetchSemanticsNode()
        assertEquals(node.size.height.toFloat(), node.boundsInRoot.height, absoluteTolerance = 0.5f, message)
    }

    @Test
    fun `every option that a key reaches is whole at once`() = runCompareTest {
        openLongMenu()
        ui.mainClock.autoAdvance = false
        fun reach(key: Key, option: Int) {
            keyboard.down(key)
            repeat(3) { ui.mainClock.advanceTimeByFrame() }
            assertWhole(option, "option $option after $key")
        }
        reach(Key.MoveEnd, 22)
        for (option in 21 downTo 1) reach(Key.DirectionUp, option)
        for (option in 2..22) reach(Key.DirectionDown, option)
        reach(Key.MoveHome, 1)
    }

    @Test
    fun `a key brings its option back after the reader scrolled away from it`() = runCompareTest {
        openLongMenu()
        keyboard.press(Key.MoveEnd)
        ui.onNodeWithText("Page 1").performScrollTo()
        settle()
        keyboard.press(Key.MoveEnd)
        assertWhole(22, "after End")
    }

    @Test
    fun `menu navigation keys do not move or change the image behind`() = runCompareTest {
        windowSize = IntSize(411, 768)
        pickers = persistentListOf(manyPagePicker(selectedId = "p1"))
        open()
        awaitShown()
        press(Key.Z)
        val offsetBefore = offset
        val scaleBefore = scale
        openPickerByPointer("Page")
        menu().assertExists()
        settle()
        for (key in listOf(Key.DirectionDown, Key.DirectionUp, Key.MoveHome, Key.MoveEnd)) {
            pressInMenu(key)
            assertEquals(offsetBefore, offset, "$key moved the image")
            assertEquals(scaleBefore, scale, "$key zoomed the image")
            assertCurrent("b")
        }
        menu().assertExists()
    }

    @Test
    fun `an open menu closes when the comparison items become empty`() = runCompareTest {
        pickers = persistentListOf(pagePicker())
        open()
        awaitShown()
        openPickerByPointer("Page")
        menu().assertExists()
        items = emptyList()
        settle()
        menu().assertDoesNotExist()
        picker("Page").assertIsNotEnabled()
    }

    @Test
    fun `an open menu closes when its picker has no options left`() = runCompareTest {
        pickers = persistentListOf(pagePicker())
        open()
        awaitShown()
        openPickerByPointer("Page")
        menu().assertExists()
        pickers = persistentListOf(pagePicker().copy(options = persistentListOf()))
        settle()
        menu().assertDoesNotExist()
    }
}

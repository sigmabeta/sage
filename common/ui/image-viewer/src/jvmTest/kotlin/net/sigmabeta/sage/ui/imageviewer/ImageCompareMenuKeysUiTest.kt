@file:OptIn(ExperimentalTestApi::class)

package net.sigmabeta.sage.ui.imageviewer

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.unit.IntSize
import kotlinx.collections.immutable.persistentListOf
import net.sigmabeta.sage.appcomm.SageAction
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Keys held while a picker's menu closes stay spent until they are released. */
class ImageCompareMenuKeysUiTest {
    /** Presses [key] on the menu, which closes it, then sends its repeats and release to the window. */
    private fun CompareScene.holdKeyThroughClosing(key: Key) {
        menu().performKeyInput { keyDown(key) }
        settle()
        menu().assertDoesNotExist()
        picker("Page").performKeyInput {
            keyDown(key)
            advanceEventTime(800)
            keyUp(key)
        }
        settle()
    }

    @Test
    fun `holding Escape or Back through closing a menu does not leave, and a later press leaves once`() =
        runCompareTest {
            pickers = persistentListOf(pagePicker())
            open()
            awaitShown()
            for (key in listOf(Key.Escape, Key.Back)) {
                actions.clear()
                openPickerByPointer("Page")
                menu().assertExists()
                holdKeyThroughClosing(key)
                assertEquals(emptyList(), sent<SageAction.DeviceBack>(), "held $key must not leave")
                picker("Page").performKeyInput { pressKey(key) }
                settle()
                assertEquals(1, sent<SageAction.DeviceBack>().size, "a later $key leaves once")
            }
        }

    @Test
    fun `losing the window focus while Escape is held keeps it spent until release`() = runCompareTest {
        pickers = persistentListOf(pagePicker())
        open()
        awaitShown()
        openPickerByPointer("Page")
        menu().performKeyInput { keyDown(Key.Escape) }
        settle()
        menu().assertDoesNotExist()
        isWindowFocused = false
        settle()
        isWindowFocused = true
        settle()
        picker("Page").performKeyInput {
            keyDown(Key.Escape)
            advanceEventTime(800)
            keyUp(Key.Escape)
        }
        settle()
        assertEquals(emptyList(), sent<SageAction.DeviceBack>())
        picker("Page").performKeyInput { pressKey(Key.Escape) }
        settle()
        assertEquals(1, sent<SageAction.DeviceBack>().size)
    }

    private fun CompareScene.openWithHeldEnter() {
        picker("Page").requestFocus()
        picker("Page").performKeyInput { keyDown(Key.Enter) }
        settle()
        menu().assertExists()
    }

    private fun CompareScene.releaseHeldEnter() {
        picker("Page").performKeyInput { advanceEventTime(800) }
        settle()
    }

    private fun CompareScene.finishHeldEnter() {
        picker("Page").performKeyInput { keyUp(Key.Enter) }
        settle()
    }

    @Test
    fun `a menu closed by a choice while Enter is held stays closed until Enter is released`() = runCompareTest {
        pickers = persistentListOf(pagePicker())
        open()
        awaitShown()
        openWithHeldEnter()
        ui.onNodeWithText("Profile page").performMouseInput { click() }
        settle()
        menu().assertDoesNotExist()
        releaseHeldEnter()
        menu().assertDoesNotExist()
        picker("Page").assertIsFocused()
        finishHeldEnter()
        picker("Page").performKeyInput { pressKey(Key.Enter) }
        settle()
        menu().assertExists()
    }

    @Test
    fun `a menu closed by a click outside while Enter is held stays closed until Enter is released`() =
        runCompareTest {
            pickers = persistentListOf(pagePicker())
            open()
            awaitShown()
            openWithHeldEnter()
            menu().performMouseInput { click(Offset(300f, 100f)) }
            settle()
            menu().assertDoesNotExist()
            releaseHeldEnter()
            menu().assertDoesNotExist()
            picker("Page").assertIsFocused()
            finishHeldEnter()
            picker("Page").performKeyInput { pressKey(Key.Enter) }
            settle()
            menu().assertExists()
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

    @Test
    fun `holding Enter or Space on a picker keeps the menu open until a later press chooses`() = runCompareTest {
        for (key in listOf(Key.Enter, Key.Spacebar)) {
            actions.clear()
            pickers = persistentListOf(pagePicker())
            open()
            awaitShown()
            picker("Page").requestFocus()
            picker("Page").performKeyInput { keyDown(key) }
            settle()
            menu().assertExists()
            menu().performKeyInput {
                keyDown(key)
                advanceEventTime(800)
                keyUp(key)
            }
            settle()
            picker("Page").performKeyInput { keyUp(key) }
            settle()
            menu().assertExists()
            assertEquals(emptyList(), sent<ImageCompareAction.PickerSelected>(), "held $key chose nothing")
            ui.onNodeWithText("Profile page").requestFocus()
            settle()
            menu().performKeyInput { pressKey(key) }
            settle()
            menu().assertDoesNotExist()
            assertEquals(
                listOf("profile"),
                sent<ImageCompareAction.PickerSelected>().map { it.optionId },
                "a later $key chooses",
            )
        }
    }

    @Test
    fun `holding Enter while choosing an option does not open the menu again`() = runCompareTest {
        pickers = persistentListOf(pagePicker())
        open()
        awaitShown()
        openPickerByKey("Page", Key.Enter)
        ui.onNodeWithText("Profile page").requestFocus()
        settle()
        menu().performKeyInput { keyDown(Key.Enter) }
        settle()
        menu().assertDoesNotExist()
        assertEquals(listOf("profile"), sent<ImageCompareAction.PickerSelected>().map { it.optionId })
        picker("Page").assertIsFocused()
        picker("Page").performKeyInput {
            keyDown(Key.Enter)
            advanceEventTime(800)
            keyUp(Key.Enter)
        }
        settle()
        menu().assertDoesNotExist()
        picker("Page").performKeyInput { pressKey(Key.Enter) }
        settle()
        menu().assertExists()
    }

    @Test
    fun `holding Space while choosing an option does not open the menu again`() = runCompareTest {
        pickers = persistentListOf(pagePicker())
        open()
        awaitShown()
        openPickerByKey("Page", Key.Enter)
        ui.onNodeWithText("Profile page").requestFocus()
        settle()
        menu().performKeyInput { keyDown(Key.Spacebar) }
        settle()
        menu().assertDoesNotExist()
        assertEquals(listOf("profile"), sent<ImageCompareAction.PickerSelected>().map { it.optionId })
        picker("Page").assertIsFocused()
        picker("Page").performKeyInput {
            keyDown(Key.Spacebar)
            advanceEventTime(800)
            keyUp(Key.Spacebar)
        }
        settle()
        menu().assertDoesNotExist()
        picker("Page").performKeyInput { pressKey(Key.Spacebar) }
        settle()
        menu().assertExists()
    }
}

@file:OptIn(ExperimentalTestApi::class)

package net.sigmabeta.sage.ui.imageviewer

import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.unit.IntSize
import kotlinx.collections.immutable.persistentListOf
import net.sigmabeta.sage.appcomm.SageAction
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The controls' choices, states, targets and tooltips. */
class ImageCompareControlsUiTest {
    @Test
    fun `the flip parts are radio buttons chosen by pointer and by keys`() = runCompareTest {
        open()
        awaitShown()
        val before = ui.onNode(hasText("Before").and(hasClickAction()))
        val after = ui.onNode(hasText("After").and(hasClickAction()))
        val both = ui.onNode(hasText("Both").and(hasClickAction()))
        before.assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton))
        after.assertIsSelected()
        before.assertIsNotSelected()
        assertTrue(
            ui.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.SelectableGroup))
                .fetchSemanticsNodes().isNotEmpty(),
        )
        before.performMouseInput { click() }
        settle()
        assertEquals(CompareShow.BEFORE, state.shown)
        stage.assertIsFocused()
        press(Key.Spacebar)
        assertEquals(CompareShow.AFTER, state.shown, "space flips the image, not the part")
        both.requestFocus()
        press(Key.Enter)
        assertEquals(CompareShow.BOTH, state.shown)
        press(Key.Spacebar)
        assertEquals(CompareShow.BOTH, state.shown, "space presses the chosen part again, which changes nothing")
        before.requestFocus()
        press(Key.Spacebar)
        assertEquals(CompareShow.BEFORE, state.shown)
        after.performMouseInput { click() }
        settle()
        stage.assertIsFocused()
        press(Key.Spacebar)
        assertEquals(CompareShow.BEFORE, state.shown)
        assertEquals(
            listOf(
                CompareShow.BEFORE,
                CompareShow.AFTER,
                CompareShow.BOTH,
                CompareShow.BEFORE,
                CompareShow.AFTER,
                CompareShow.BEFORE,
            ),
            sent<ImageCompareAction.ShowChanged>().map { it.show },
        )
    }

    @Test
    fun `every control has a target of at least 48 dp`() = runCompareTest {
        windowSize = IntSize(411, 914)
        setLabelsAndPickers()
        open()
        awaitShown()
        val nodes = listOf(
            ui.onNodeWithText("Before"),
            ui.onNodeWithText("After"),
            ui.onNodeWithText("Both"),
            ui.onNodeWithContentDescription("Highlight"),
            ui.onNodeWithContentDescription("Zoom"),
            ui.onNodeWithContentDescription("Previous"),
            ui.onNodeWithContentDescription("Next"),
            picker("Page"),
            picker("Size"),
        )
        nodes.forEach { node ->
            val bounds = node.rootBounds()
            assertTrue(bounds.width >= 48f, "width of $bounds")
            assertTrue(bounds.height >= 48f, "height of $bounds")
        }
    }

    @Test
    fun `at 200 percent the tick is dropped and the parts keep equal widths`() = runCompareTest {
        windowSize = IntSize(411, 914)
        open()
        awaitShown()
        val before = ui.onNodeWithText("Before").rootBounds()
        val after = ui.onNodeWithText("After").rootBounds()
        val both = ui.onNodeWithText("Both").rootBounds()
        assertSameWidth(before.width, after.width, "before/after")
        assertSameWidth(after.width, both.width, "after/both")
        assertEquals(1, ui.onAllNodesWithTag(TICK_TAG, useUnmergedTree = true).fetchSemanticsNodes().size)
        fontScale = 2f
        settle()
        val beforeBig = ui.onNodeWithText("Before").rootBounds()
        val afterBig = ui.onNodeWithText("After").rootBounds()
        val bothBig = ui.onNodeWithText("Both").rootBounds()
        assertSameWidth(beforeBig.width, afterBig.width, "before/after at 200%")
        assertSameWidth(afterBig.width, bothBig.width, "after/both at 200%")
        assertEquals(0, ui.onAllNodesWithTag(TICK_TAG, useUnmergedTree = true).fetchSemanticsNodes().size)
        assertTrue(beforeBig.height >= 48f)
    }

    @Test
    fun `an added image disables the parts it lacks and the change controls`() = runCompareTest {
        open(listOf(comparison("b", before = null, areas = emptyList())))
        awaitShown()
        ui.onNodeWithText("Before").assertIsNotEnabled()
        ui.onNodeWithText("Both").assertIsNotEnabled()
        ui.onNodeWithText("After").assertIsEnabled().assertIsSelected()
        ui.onNodeWithContentDescription("Highlight").assertIsNotEnabled()
        ui.onNodeWithContentDescription("Zoom").assertIsNotEnabled()
    }

    @Test
    fun `a removed image disables After and Both`() = runCompareTest {
        open(listOf(comparison("b", after = null, areas = emptyList()), comparison("c")))
        awaitShown()
        ui.onNodeWithText("After").assertIsNotEnabled()
        ui.onNodeWithText("Both").assertIsNotEnabled()
        ui.onNodeWithText("Before").assertIsEnabled().assertIsSelected()
        ui.onNodeWithContentDescription("Highlight").assertIsNotEnabled()
        ui.onNodeWithContentDescription("Zoom").assertIsNotEnabled()
    }

    @Test
    fun `without items every control is disabled and no part is chosen`() = runCompareTest {
        pickers = persistentListOf(sizePicker())
        open(emptyList())
        listOf("Before", "After", "Both").forEach {
            ui.onNodeWithText(it).assertIsNotEnabled().assertIsNotSelected()
        }
        listOf("Highlight", "Zoom", "Previous", "Next", "Size").forEach {
            ui.onNodeWithContentDescription(it, substring = true).assertIsNotEnabled()
        }
        assertEquals(emptyList(), actions.toList())
    }

    @Test
    fun `while loading the parts work and Highlight and Zoom are disabled`() = runCompareTest {
        images.pending += "b-new"
        open()
        ui.onNodeWithText("Before").assertIsEnabled()
        ui.onNodeWithText("Both").assertIsEnabled()
        ui.onNodeWithText("After").assertIsEnabled().assertIsSelected()
        ui.onNodeWithContentDescription("Highlight").assertIsNotEnabled()
        ui.onNodeWithContentDescription("Zoom").assertIsNotEnabled()
    }

    @Test
    fun `Highlight and Zoom are toggles by pointer and key, and space after a click flips`() =
        runCompareTest {
            open()
            awaitShown()
            val highlight = ui.onNodeWithContentDescription("Highlight")
            highlight.assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Checkbox))
            highlight.assertIsOff().assertIsEnabled()
            highlight.performMouseInput { click() }
            settle()
            assertTrue(state.isHighlightOn)
            highlight.assertIsOn()
            assertEquals(
                listOf(ImageCompareAction.HighlightToggled(true)),
                sent<ImageCompareAction.HighlightToggled>(),
            )
            stage.assertIsFocused()
            press(Key.Spacebar)
            assertEquals(CompareShow.BEFORE, state.shown)
            assertTrue(state.isHighlightOn, "space flipped the image")
            highlight.requestFocus()
            press(Key.Spacebar)
            assertFalse(state.isHighlightOn)
            press(Key.Enter)
            assertTrue(state.isHighlightOn)

            val zoom = ui.onNodeWithContentDescription("Zoom")
            zoom.assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Checkbox))
            zoom.assertIsOff().assertIsEnabled()
            zoom.performMouseInput { click() }
            settle()
            assertTrue(state.isZoomed)
            stage.assertIsFocused()
            zoom.assertIsOn()
            assertEquals(listOf("b"), sent<ImageCompareAction.ZoomedToChange>().map { it.key })
            press(Key.Spacebar)
            assertEquals(CompareShow.AFTER, state.shown)
            zoom.requestFocus()
            press(Key.Enter)
            assertTrue(state.isZoomed)
            assertEquals(2, sent<ImageCompareAction.ZoomedToChange>().size)
        }

    @Test
    fun `Previous and Next move by pointer and key, and space after a click flips`() = runCompareTest {
        open()
        awaitShown()
        val next = ui.onNodeWithContentDescription("Next")
        next.performMouseInput { click() }
        settle()
        assertCurrent("c")
        stage.assertIsFocused()
        press(Key.Spacebar)
        assertEquals(CompareShow.BEFORE, state.shown)
        ui.onNodeWithContentDescription("Previous").performMouseInput { click() }
        settle()
        assertCurrent("b")
        next.requestFocus()
        press(Key.Enter)
        assertCurrent("c")
        ui.onNodeWithContentDescription("Previous").requestFocus()
        press(Key.Spacebar)
        assertCurrent("b")
    }

    @Test
    fun `a picker speaks its name and value once with the dropdown role`() = runCompareTest {
        pickers = persistentListOf(pagePicker(), sizePicker())
        open()
        awaitShown()
        val node = ui.onNodeWithContentDescription("Page, 1 of 3 Pages")
        val config = node.fetchSemanticsNode().config
        assertEquals(listOf("Page, 1 of 3 Pages"), config[SemanticsProperties.ContentDescription])
        assertNull(config.getOrNull(SemanticsProperties.Text), "the visual text is not spoken twice")
        assertEquals(Role.DropdownList, config[SemanticsProperties.Role])
        node.assertHasClickAction()
    }

    @Test
    fun `pickers say their description and text, and open the menu by pointer and key`() =
        runCompareTest {
            pickers = persistentListOf(pagePicker(), sizePicker())
            open()
            awaitShown()
            val pageButton = picker("Page")
            val config = pageButton.fetchSemanticsNode().config
            assertEquals(listOf("Page, 1 of 3 Pages"), config[SemanticsProperties.ContentDescription])
            assertNull(config.getOrNull(SemanticsProperties.Text))
            pageButton.assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.DropdownList))
            openPickerByKey("Page", Key.Enter)
            menu().assertExists()
            ui.onNodeWithText("Settings page").assertExists()
            pressInMenu(Key.Escape)
            menu().assertDoesNotExist()
            picker("Page").assertIsFocused()
            openPickerByKey("Page", Key.Spacebar)
            menu().assertExists()
            pressInMenu(Key.Escape)
            menu().assertDoesNotExist()
            picker("Page").assertIsFocused()
            openPickerByPointer("Size")
            menu().assertExists()
            pressInMenu(Key.Escape)
            menu().assertDoesNotExist()
            stage.assertIsFocused()
        }

    @Test
    fun `the menu opens above the controls, marks the chosen and chooses once`() = runCompareTest {
        windowSize = IntSize(411, 768)
        pickers = persistentListOf(pagePicker(selectedId = "profile"), sizePicker())
        open()
        awaitShown()
        openPickerByPointer("Page")
        menu().assertExists()
        val controls = ui.onNodeWithTag(IMAGE_COMPARE_CONTROLS_TAG).rootBounds()
        val menuBounds = menu().rootBounds()
        assertEquals(controls.top, menuBounds.bottom, absoluteTolerance = 1.5f)
        ui.onNodeWithText("Profile page")
            .assertIsSelected()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton))
        ui.onNodeWithText("Settings page").assertIsNotSelected()
        ui.onNodeWithText("Content").assertExists()
        ui.onNodeWithText("Settings page").performMouseInput { click() }
        settle()
        menu().assertDoesNotExist()
        assertEquals(
            listOf("page" to "settings"),
            sent<ImageCompareAction.PickerSelected>().map { it.pickerId to it.optionId },
        )
        stage.assertIsFocused()
        openPickerByPointer("Page")
        ui.onNodeWithText("Profile page").performMouseInput { click() }
        settle()
        menu().assertDoesNotExist()
        assertEquals(1, sent<ImageCompareAction.PickerSelected>().size, "choosing the chosen one only closes")
    }

    @Test
    fun `a long menu is at most 60 percent high, scrolls and opens with the chosen in sight`() =
        runCompareTest {
            windowSize = IntSize(411, 768)
            pickers = persistentListOf(manyPagePicker(selectedId = "p16"))
            open()
            awaitShown()
            openPickerByPointer("Page")
            menu().assertExists()
            val menuBounds = menu().rootBounds()
            assertTrue(menuBounds.height <= 768f * 0.6f + 1f, "menu was ${menuBounds.height} high")
            val chosen = ui.onNodeWithText("Page 16").rootBounds()
            assertTrue(
                chosen.top >= menuBounds.top - 1f && chosen.bottom <= menuBounds.bottom + 1f,
                "chosen $chosen not within $menuBounds",
            )
            ui.onNodeWithText("Page 22").performScrollTo()
            settle()
            val last = ui.onNodeWithText("Page 22").rootBounds()
            assertTrue(
                last.top >= menuBounds.top - 1f && last.bottom <= menuBounds.bottom + 1f,
                "last $last not within $menuBounds",
            )
        }

    @Test
    fun `Escape and Back with a menu open close only the menu`() = runCompareTest {
        pickers = persistentListOf(pagePicker())
        open()
        awaitShown()
        openPickerByKey("Page")
        menu().assertExists()
        pressInMenu(Key.Escape)
        menu().assertDoesNotExist()
        assertEquals(emptyList(), actions.toList())
        picker("Page").assertIsFocused()
        openPickerByPointer("Page")
        menu().assertExists()
        pressInMenu(Key.Back)
        menu().assertDoesNotExist()
        assertEquals(emptyList(), sent<SageAction.DeviceBack>())
        stage.assertIsFocused()
    }

    @Test
    fun `closing gives focus to the picker after the keyboard and to the image after a pointer`() =
        runCompareTest {
            pickers = persistentListOf(pagePicker(selectedId = "settings"))
            open()
            awaitShown()
            openPickerByKey("Page")
            ui.onNodeWithText("Profile page").performMouseInput { click() }
            settle()
            picker("Page").assertIsFocused()
            openPickerByPointer("Page")
            ui.onNodeWithText("Settings page").performMouseInput { click() }
            settle()
            stage.assertIsFocused()
        }

    @Test
    fun `tooltips name controls and keys on hover and on keyboard focus`() = runCompareTest {
        pickers = persistentListOf(sizePicker())
        open()
        awaitShown()
        val highlight = ui.onNodeWithContentDescription("Highlight")
        highlight.performMouseInput { moveTo(center) }
        settle()
        ui.onNodeWithText("Highlight (H)").assertExists().assertHasNoClickAction()
        highlight.performMouseInput { click() }
        settle()
        assertTrue(state.isHighlightOn, "the tooltip did not block the control")
        highlight.performMouseInput { exit() }
        settle()
        ui.onNodeWithText("Highlight (H)").assertDoesNotExist()
        listOf(
            "Both" to "Both (B)",
            "Before" to "Before (F)",
            "After" to "After (F)",
        ).forEach { (control, tip) ->
            ui.onNodeWithText(control).requestFocus()
            settle()
            ui.onNodeWithText(tip).assertExists()
                .assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.Focused))
            ui.onNodeWithText(control).assertIsFocused()
        }
        ui.onNodeWithContentDescription("Zoom").requestFocus()
        settle()
        ui.onNodeWithText("Zoom (Z)").assertExists()
        picker("Size").requestFocus()
        settle()
        ui.onNodeWithText("Size (D)").assertExists()
        ui.onNodeWithContentDescription("Previous").requestFocus()
        settle()
        ui.onNodeWithText("Previous").assertExists()
        ui.onNodeWithContentDescription("Next").requestFocus()
        settle()
        ui.onNodeWithText("Next").assertExists()
    }

    @Test
    fun `a picker shows no tooltip while its menu is open`() = runCompareTest {
        pickers = persistentListOf(sizePicker())
        open()
        awaitShown()
        picker("Size").requestFocus()
        settle()
        ui.onNodeWithText("Size (D)").assertExists()
        keyboard.press(Key.Enter)
        menu().assertExists()
        ui.onNodeWithText("Size (D)").assertDoesNotExist()
        keyboard.press(Key.Escape)
        picker("Size").assertIsFocused()
    }

    @Test
    fun `a hovered picker's tooltip goes when its menu opens`() = runCompareTest {
        pickers = persistentListOf(sizePicker())
        open()
        awaitShown()
        picker("Size").performMouseInput { moveTo(center) }
        settle()
        ui.onNodeWithText("Size (D)").assertExists()
        openPickerByPointer("Size")
        menu().assertExists()
        ui.onNodeWithText("Size (D)").assertDoesNotExist()
    }

    @Test
    fun `the top bar's own action stays in the focus order`() = runCompareTest {
        topBarActions = { TextButton(onClick = {}) { Text("Own") } }
        open()
        awaitShown()
        press(Key.Tab)
        ui.onNodeWithContentDescription("Back").assertIsFocused()
        press(Key.Tab)
        ui.onNodeWithText("Own").assertIsFocused()
    }
}

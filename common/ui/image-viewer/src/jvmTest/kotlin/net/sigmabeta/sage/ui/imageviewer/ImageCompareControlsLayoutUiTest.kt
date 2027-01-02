@file:OptIn(ExperimentalTestApi::class)

package net.sigmabeta.sage.ui.imageviewer

import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.unit.IntSize
import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Where the controls sit, their focus order, and what large text and short windows do to them. */
class ImageCompareControlsLayoutUiTest {
    @Test
    fun `the focus order is the same in every arrangement`() = runCompareTest {
        topBarActions = { TextButton(onClick = {}) { Text("Own") } }
        pickers = persistentListOf(pagePicker(text = "1 of 22 Pages"), sizePicker())
        open()
        awaitShown()
        val expected = listOf(
            hasContentDescription("Back"),
            hasText("Own"),
            hasContentDescription("Page", substring = true),
            hasContentDescription("Size", substring = true),
            hasContentDescription("Highlight"),
            hasContentDescription("Zoom"),
            hasContentDescription("Previous"),
            hasText("Before"),
            hasText("After"),
            hasText("Both"),
            hasContentDescription("Next"),
        )
        for ((width, height) in listOf(411 to 914, 900 to 900, 914 to 411)) {
            resize(width, height)
            stage.requestFocus()
            settle()
            stage.assertIsFocused()
            expected.forEach { matcher ->
                press(Key.Tab)
                ui.onNode(matcher).assertIsFocused()
            }
        }
    }

    @Test
    fun `at 200 percent nothing is cut off or overlaps and the image stays visible`() = runCompareTest {
        setLabelsAndPickers(fontScale = 2f)
        windowSize = IntSize(411, 914)
        open()
        awaitShown()
        for ((width, height) in listOf(411 to 914, 840 to 900, 914 to 411)) {
            resize(width, height)
            assertLayoutOkay(width, height)
        }
    }

    private fun CompareScene.assertLayoutOkay(width: Int, height: Int) {
        val window = Rect(0f, 0f, width.toFloat(), height.toFloat())
        val stageBounds = stage.rootBounds()
        val controls = ui.onNodeWithTag(IMAGE_COMPARE_CONTROLS_TAG).rootBounds()
        assertWithin(controls, window, "controls")
        assertTrue(stageBounds.width > 0f && stageBounds.height > 0f, "stage $stageBounds")
        val isAtSide = width >= 600 && height < 480
        if (isAtSide) {
            assertTrue(stageBounds.right <= controls.left + 1f, "stage beside controls")
            assertTrue(controls.width <= 360.5f, "side width ${controls.width}")
        } else {
            assertTrue(stageBounds.bottom <= controls.top + 1f, "stage above controls")
            assertTrue(stageBounds.height >= 40f, "image keeps room: $stageBounds")
        }
        val nodes = listOf(
            ui.onNodeWithText("Picture 5 of 11"),
            ui.onNodeWithText("Size changed"),
            picker("Page"),
            picker("Size"),
            ui.onNodeWithContentDescription("Highlight"),
            ui.onNodeWithContentDescription("Zoom"),
            ui.onNodeWithContentDescription("Previous"),
            ui.onNodeWithText("Before"),
            ui.onNodeWithText("After"),
            ui.onNodeWithText("Both"),
            ui.onNodeWithContentDescription("Next"),
        )
        val bounds = nodes.map { it.rootBounds() }
        bounds.forEach { assertWithin(it, controls, "control") }
        for (i in bounds.indices) {
            for (j in i + 1 until bounds.size) {
                assertFalse(bounds[i].overlaps(bounds[j]), "${bounds[i]} overlaps ${bounds[j]}")
            }
        }
        val before = ui.onNodeWithText("Before").rootBounds()
        val after = ui.onNodeWithText("After").rootBounds()
        val both = ui.onNodeWithText("Both").rootBounds()
        assertSameWidth(before.width, after.width, "before/after at $width x $height")
        assertSameWidth(after.width, both.width, "after/both at $width x $height")
    }

    @Test
    fun `controls scroll when they need more room than a short window, and the image keeps room`() =
        runCompareTest {
            windowSize = IntSize(400, 250)
            setLabelsAndPickers(fontScale = 2f)
            open()
            awaitShown()
            val stageBounds = stage.rootBounds()
            val controls = ui.onNodeWithTag(IMAGE_COMPARE_CONTROLS_TAG).rootBounds()
            assertTrue(stageBounds.height >= 40f, "stage $stageBounds")
            assertTrue(controls.top >= stageBounds.bottom - 1f, "controls below stage")
            assertTrue(controls.height < 250f - 64f - 40f, "controls were ${controls.height} high")
            val next = ui.onNodeWithContentDescription("Next")
            next.performScrollTo()
            settle()
            assertWithin(next.rootBounds(), controls, "next")
        }

    @Test
    fun `at the side the menu opens above the picker's button`() = runCompareTest {
        windowSize = IntSize(914, 411)
        pickers = persistentListOf(sizePicker())
        open()
        awaitShown()
        val button = picker("Size").rootBounds()
        openPickerByPointer("Size")
        menu().assertExists()
        val menuBounds = menu().rootBounds()
        assertEquals(button.top, menuBounds.bottom, absoluteTolerance = 1.5f)
        assertWithin(menuBounds, Rect(0f, 0f, 914f, 411f), "menu")
    }
}

@file:OptIn(ExperimentalTestApi::class)

package net.sigmabeta.sage.ui.imageviewer

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.unit.IntSize
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import net.sigmabeta.sage.components.ImageCardLabel
import net.sigmabeta.sage.components.LabelTone
import kotlin.math.abs
import kotlin.test.assertTrue

internal const val MENU_TAG = "sage.imageCompare.menu"
internal const val TICK_TAG = "sage.imageCompare.tick"

internal val SIZE_OPTIONS = listOf(
    ComparePickerOption("small", "Small", "384 × 640 dp"),
    ComparePickerOption("standard", "Standard", "412 × 915 dp"),
    ComparePickerOption("large", "Large", "1280 × 800 dp"),
).toImmutableList()

internal fun sizePicker(selectedId: String = "standard") =
    ComparePicker("size", "Standard", "Size", SIZE_OPTIONS, selectedId, Key.D)

internal val PAGE_OPTIONS = listOf(
    ComparePickerOption("settings", "Settings page", "General"),
    ComparePickerOption("profile", "Profile page", "General"),
    ComparePickerOption("details", "Details page", "Content"),
).toImmutableList()

internal fun pagePicker(selectedId: String = "settings", text: String = "1 of 3 Pages") =
    ComparePicker("page", text, "Page", PAGE_OPTIONS, selectedId, Key.S)

internal fun manyPagePicker(selectedId: String = "p16") = ComparePicker(
    id = "page",
    text = "1 of 22 Pages",
    description = "Page",
    options = (1..22).map { ComparePickerOption("p$it", "Page $it", "Group $it") }.toImmutableList(),
    selectedId = selectedId,
    key = Key.S,
)

internal fun mockLabels() = persistentListOf(
    ImageCardLabel("Picture 5 of 11", LabelTone.NEUTRAL),
    ImageCardLabel("Size changed", LabelTone.NOTICE),
)

internal fun CompareScene.picker(description: String): SemanticsNodeInteraction =
    ui.onNodeWithContentDescription(description, substring = true)

internal fun CompareScene.openPickerByPointer(description: String) {
    picker(description).performMouseInput { click() }
    settle()
}

internal fun CompareScene.openPickerByKey(description: String, key: Key = Key.Enter) {
    picker(description).requestFocus()
    picker(description).performKeyInput { keyDown(key) }
    settle()
    menu().assertExists()
    // The release reaches the option that got the focus, as it does in a real window.
    menu().performKeyInput {
        keyDown(key)
        keyUp(key)
    }
    picker(description).performKeyInput { keyUp(key) }
    settle()
}

internal fun CompareScene.menu(): SemanticsNodeInteraction = ui.onNodeWithTag(MENU_TAG)

internal fun CompareScene.pressInMenu(key: Key) {
    if (key != Key.Escape && key != Key.Back) {
        menu().performKeyInput { pressKey(key) }
        settle()
        return
    }
    // The popup closes on the press; its repeats and release then reach the window, as they do in a real one.
    menu().performKeyInput { keyDown(key) }
    settle()
    stage.performKeyInput {
        keyDown(key)
        advanceEventTime(800)
        keyUp(key)
    }
    settle()
}

internal fun SemanticsNodeInteraction.rootBounds(): Rect = fetchSemanticsNode().boundsInRoot

internal fun SemanticsNode.rootBounds(): Rect = boundsInRoot

internal fun assertSameWidth(expected: Float, actual: Float, what: String) {
    assertTrue(abs(expected - actual) <= 1f, "$what: expected $expected, was $actual")
}

internal fun assertWithin(inner: Rect, outer: Rect, what: String) {
    assertTrue(
        inner.left >= outer.left - 1f && inner.top >= outer.top - 1f &&
            inner.right <= outer.right + 1f && inner.bottom <= outer.bottom + 1f,
        "$what $inner is not within $outer",
    )
}

internal fun CompareScene.setLabelsAndPickers(fontScale: Float = 1f) {
    customLabels = mockLabels()
    pickers = persistentListOf(pagePicker(text = "1 of 22 Pages"), sizePicker())
    this.fontScale = fontScale
}

internal fun CompareScene.resize(width: Int, height: Int = HEIGHT) {
    windowSize = IntSize(width, height)
    settle()
}

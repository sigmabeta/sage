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
    ComparePickerOption("small", "Small Phone", "384 × 640 dp"),
    ComparePickerOption("mid", "Mid Phone", "412 × 915 dp"),
    ComparePickerOption("beeg", "Beeg Tablet", "1280 × 800 dp"),
).toImmutableList()

internal fun sizePicker(selectedId: String = "mid") =
    ComparePicker("size", "Mid Phone", "Size", SIZE_OPTIONS, selectedId, Key.D)

internal val STATE_OPTIONS = listOf(
    ComparePickerOption("shell", "Shell workers", "Shell"),
    ComparePickerOption("task", "Worker task detail", "Shell"),
    ComparePickerOption("claimed", "Worker detail claimed", "Workers"),
).toImmutableList()

internal fun statePicker(selectedId: String = "shell", text: String = "1 of 3 States") =
    ComparePicker("state", text, "State", STATE_OPTIONS, selectedId, Key.S)

internal fun manyStatePicker(selectedId: String = "s16") = ComparePicker(
    id = "state",
    text = "1 of 22 States",
    description = "State",
    options = (1..22).map { ComparePickerOption("s$it", "State $it", "Group $it") }.toImmutableList(),
    selectedId = selectedId,
    key = Key.S,
)

internal fun mockLabels() = persistentListOf(
    ImageCardLabel("Entry 5 of 11", LabelTone.NEUTRAL),
    ImageCardLabel("Size changed", LabelTone.NOTICE),
)

internal fun CompareScene.picker(description: String): SemanticsNodeInteraction =
    ui.onNodeWithContentDescription(description)

internal fun CompareScene.openPickerByPointer(description: String) {
    picker(description).performMouseInput { click() }
    settle()
}

internal fun CompareScene.openPickerByKey(description: String, key: Key = Key.Enter) {
    picker(description).requestFocus()
    picker(description).performKeyInput { pressKey(key) }
    settle()
}

internal fun CompareScene.menu(): SemanticsNodeInteraction = ui.onNodeWithTag(MENU_TAG)

internal fun CompareScene.pressInMenu(key: Key) {
    menu().performKeyInput { pressKey(key) }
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
    pickers = persistentListOf(statePicker(text = "1 of 22 States"), sizePicker())
    this.fontScale = fontScale
}

internal fun CompareScene.resize(width: Int, height: Int = HEIGHT) {
    windowSize = IntSize(width, height)
    settle()
}

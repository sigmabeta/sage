@file:OptIn(ExperimentalTestApi::class)

package net.sigmabeta.sage.ui.imageviewer

import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.requestFocus
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** What a screen reader is told, and where the keyboard focus is. */
class ImageCompareAccessUiTest {
    private fun CompareScene.stageConfig() = stage.fetchSemanticsNode().config

    private fun CompareScene.description() = stageConfig()[SemanticsProperties.ContentDescription].single()

    @Test
    fun `the image says what is shown and what a click does`() = runCompareTest {
        open()
        assertEquals(Role.Image, stageConfig()[SemanticsProperties.Role])
        assertEquals("Image b-new", description())
        assertEquals("Show Before", stageConfig()[SemanticsActions.OnClick].label)
        stage.performSemanticsAction(SemanticsActions.OnClick)
        settle()
        assertEquals("Image b-old", description())
        assertEquals("Show After", stageConfig()[SemanticsActions.OnClick].label)
        press(Key.B)
        assertEquals("Both of b", description())
        assertEquals("Show Before", stageConfig()[SemanticsActions.OnClick].label)
    }

    @Test
    fun `its actions go to the next and the previous comparison`() = runCompareTest {
        open()
        val actions = stageConfig()[SemanticsActions.CustomActions]
        assertEquals(listOf("Next", "Previous"), actions.map { it.label })
        ui.runOnIdle { actions.first().action() }
        settle()
        assertEquals("Image c-new", description())
        assertEquals(listOf("Previous"), stageConfig()[SemanticsActions.CustomActions].map { it.label })
        ui.onNodeWithContentDescription("Image b-new").assertDoesNotExist()
    }

    @Test
    fun `a single image has no click`() = runCompareTest {
        open(listOf(comparison("b", before = null, areas = emptyList())))
        assertNull(stageConfig().getOrNull(SemanticsActions.OnClick))
    }

    @Test
    fun `a flip is announced by its name, and another comparison by its own alone`() = runCompareTest {
        open()
        assertNull(news)
        tap()
        assertEquals("Before", news)
        // It becomes the new version with that, which isn't said as well.
        press(Key.DirectionRight)
        assertEquals("Now c", news)
        press(Key.B)
        assertEquals("Both", news)
        press(Key.B)
        assertEquals("After", news)
        assertNull(stageConfig().getOrNull(SemanticsProperties.LiveRegion), "the image doesn't say it again")
    }

    @Test
    fun `the image has the focus from the start, and tab goes on to the top bar and the controls`() = runCompareTest {
        open()
        awaitShown()
        stage.assertIsFocused()
        press(Key.Tab)
        ui.onNodeWithContentDescription("Back").assertIsFocused()
        press(Key.Tab)
        ui.onNodeWithContentDescription("Highlight").assertIsFocused()
        press(Key.Tab)
        ui.onNodeWithContentDescription("Zoom").assertIsFocused()
        press(Key.Tab)
        ui.onNodeWithContentDescription("Previous").assertIsFocused()
    }

    @Test
    fun `a control that was clicked gives the focus back`() = runCompareTest {
        topBarActions = { TextButton(onClick = {}) { Text("Own") } }
        open()
        for (name in listOf("Both", "Own")) {
            ui.onNodeWithText(name).performMouseInput { click() }
            settle()
            stage.assertIsFocused()
        }
        press(Key.Spacebar)
        assertEquals(CompareShow.AFTER, state.show)
        ui.onNodeWithText("Both").requestFocus()
        tap()
        stage.assertIsFocused()
    }

    @Test
    fun `space and enter press a focused control, and F flips all the same`() = runCompareTest {
        open()
        ui.onNodeWithText("Both").requestFocus()
        press(Key.Spacebar)
        assertEquals(CompareShow.BOTH, state.show)
        press(Key.Enter)
        assertEquals(CompareShow.BOTH, state.show)
        press(Key.F)
        assertEquals(CompareShow.AFTER, state.show)
        ui.onNodeWithText("Both").assertIsFocused()
    }

    @Test
    fun `the focus returns when the control that has it is disabled, and when retry goes`() = runCompareTest {
        images.failing += "c-new"
        open()
        ui.onNodeWithContentDescription("Next").requestFocus()
        press(Key.DirectionRight)
        assertCurrent("c")
        stage.assertIsFocused()

        ui.waitUntil(timeoutMillis = 5_000) { showsText("Nochmal") }
        images.pending += "c-new"
        ui.onNodeWithText("Nochmal").requestFocus()
        ui.onNodeWithText("Nochmal").performClick()
        settle()
        stage.assertIsFocused()
    }
}

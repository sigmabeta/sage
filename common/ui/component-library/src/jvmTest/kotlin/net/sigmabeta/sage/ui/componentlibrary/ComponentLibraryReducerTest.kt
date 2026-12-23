package net.sigmabeta.sage.ui.componentlibrary

import net.sigmabeta.sage.ui.composables.SageRendererStyle
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ComponentLibraryReducerTest {
    private val start = ComponentLibraryConfig()

    @Test
    fun `set layout`() {
        ComponentLibraryLayout.entries.forEach {
            assertEquals(it, start.reduce(ComponentLibraryAction.SetLayout(it)).layout)
        }
    }

    @Test
    fun `each style token is set independently`() {
        val s = ComponentLibraryStyle()
        val expected = mapOf(
            StyleToken.GRID_CELL_CORNER to s.copy(gridCellCornerRadiusDp = 3),
            StyleToken.WIDE_ITEM_CORNER to s.copy(wideItemCornerRadiusDp = 3),
            StyleToken.HERO_CORNER to s.copy(heroCornerRadiusDp = 3),
            StyleToken.ITEM_SPACING to s.copy(itemVerticalSpacingDp = 3),
            StyleToken.CARD_ELEVATION to s.copy(cardElevationDp = 3),
        )
        assertEquals(StyleToken.entries.toSet(), expected.keys)
        expected.forEach { (token, style) ->
            assertEquals(style, start.reduce(ComponentLibraryAction.SetStyle(token, 3)).style, token.name)
        }
    }

    @Test
    fun `reset restores default style`() {
        val changed = start.reduce(ComponentLibraryAction.SetStyle(StyleToken.HERO_CORNER, 0))
        assertEquals(ComponentLibraryStyle(), changed.reduce(ComponentLibraryAction.ResetStyle).style)
    }

    @Test
    fun `toggle dropdown opens then closes`() {
        val open = start.reduce(ComponentLibraryAction.ToggleDropdown("a"))
        assertEquals("a", open.expandedDropdownId)
        assertNull(open.reduce(ComponentLibraryAction.ToggleDropdown("a")).expandedDropdownId)
    }

    @Test
    fun `opening another dropdown closes the first`() {
        val open = start.reduce(ComponentLibraryAction.ToggleDropdown("a"))
        assertEquals("b", open.reduce(ComponentLibraryAction.ToggleDropdown("b")).expandedDropdownId)
    }

    @Test
    fun `selecting an option collapses the open dropdown`() {
        val open = start.reduce(ComponentLibraryAction.ToggleDropdown("a"))
        assertNull(open.reduce(ComponentLibraryAction.SetLayout(ComponentLibraryLayout.GRID)).expandedDropdownId)
        assertNull(open.reduce(ComponentLibraryAction.SetStyle(StyleToken.ITEM_SPACING, 8)).expandedDropdownId)
    }

    @Test
    fun `toggle checked flips`() {
        val off = start.reduce(ComponentLibraryAction.ToggleChecked)
        assertFalse(off.checked)
        assertTrue(off.reduce(ComponentLibraryAction.ToggleChecked).checked)
    }

    @Test
    fun `slider set and adjust clamp to range`() {
        val above = start.reduce(ComponentLibraryAction.SetSlider(SLIDER_VALUE_MAX + 1f))
        assertEquals(SLIDER_VALUE_MAX, above.sliderValue)
        val below = start.reduce(ComponentLibraryAction.SetSlider(SLIDER_VALUE_MIN - 1f))
        assertEquals(SLIDER_VALUE_MIN, below.sliderValue)
        val high = start.reduce(ComponentLibraryAction.SetSlider(SLIDER_VALUE_MAX))
        assertEquals(SLIDER_VALUE_MAX, high.reduce(ComponentLibraryAction.AdjustSlider(1f)).sliderValue)
        val low = start.reduce(ComponentLibraryAction.SetSlider(SLIDER_VALUE_MIN))
        assertEquals(SLIDER_VALUE_MIN, low.reduce(ComponentLibraryAction.AdjustSlider(-1f)).sliderValue)
        val adjusted = start.reduce(ComponentLibraryAction.AdjustSlider(SLIDER_VALUE_STEP))
        assertEquals(20f + SLIDER_VALUE_STEP, adjusted.sliderValue)
    }

    @Test
    fun `toggle level flips the hidden Level`() {
        val hidden = start.reduce(ComponentLibraryAction.ToggleLevel("used"))
        assertEquals(setOf("used"), hidden.hiddenLevelIds.toSet())
        assertTrue(hidden.reduce(ComponentLibraryAction.ToggleLevel("used")).hiddenLevelIds.isEmpty())
    }

    @Test
    fun `stepper adjust clamps to range`() {
        val high = start.copy(stepperValue = STEPPER_VALUE_MAX)
        assertEquals(STEPPER_VALUE_MAX, high.reduce(ComponentLibraryAction.AdjustStepper(1)).stepperValue)
        val low = start.copy(stepperValue = STEPPER_VALUE_MIN)
        assertEquals(STEPPER_VALUE_MIN, low.reduce(ComponentLibraryAction.AdjustStepper(-1)).stepperValue)
        assertEquals(4, start.reduce(ComponentLibraryAction.AdjustStepper(1)).stepperValue)
    }

    @Test
    fun `default style maps to default renderer style`() {
        assertEquals(SageRendererStyle(), ComponentLibraryStyle().toRendererStyle())
    }

    @Test
    fun `content is deterministic per seed`() {
        assertEquals(componentLibraryContent(7L), componentLibraryContent(7L))
    }
}

package net.sigmabeta.sage.ui.themes

import android.app.UiModeManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ThemeChoiceTest {
    private val choice = ThemeChoice()

    @Test
    fun `dark is night mode yes`() {
        assertEquals(UiModeManager.MODE_NIGHT_YES, choice.change(true))
    }

    @Test
    fun `light is night mode no`() {
        assertEquals(UiModeManager.MODE_NIGHT_NO, choice.change(false))
    }

    @Test
    fun `following the system after a pin is night mode auto`() {
        choice.change(true)

        assertEquals(UiModeManager.MODE_NIGHT_AUTO, choice.change(null))
    }

    @Test
    fun `a first null is ignored`() {
        assertNull(choice.change(null))
    }

    @Test
    fun `a launch that sends null before the stored choice tells the system once`() {
        val nightModes = listOf(null, true).mapNotNull(choice::change)

        assertEquals(listOf(UiModeManager.MODE_NIGHT_YES), nightModes)
    }

    @Test
    fun `a repeated choice is ignored`() {
        listOf(true, false, null).forEach { darkTheme ->
            choice.change(darkTheme)

            assertNull("$darkTheme", choice.change(darkTheme))
        }
    }

    @Test
    fun `a pin wins over the configuration`() {
        choice.change(true)
        assertTrue(choice.isDark(configurationIsDark = false))

        choice.change(false)
        assertFalse(choice.isDark(configurationIsDark = true))
    }

    @Test
    fun `without a pin the configuration decides`() {
        assertTrue(choice.isDark(configurationIsDark = true))
        assertFalse(choice.isDark(configurationIsDark = false))
    }
}

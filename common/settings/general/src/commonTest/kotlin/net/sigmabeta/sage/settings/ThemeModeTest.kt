package net.sigmabeta.sage.settings

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import net.sigmabeta.sage.storage.common.enumFlow
import net.sigmabeta.sage.storage.common.saveEnum
import net.sigmabeta.sage.testing.FakeStorage
import net.sigmabeta.sage.testing.PendingSave
import net.sigmabeta.sage.testing.SaveVisibility
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ThemeModeTest {
    @Test
    fun `every mode against a dark and a light system`() {
        // mode, dark override, isDark(system dark), isDark(system light)
        val table = listOf(
            listOf(ThemeMode.LIGHT, false, false, false),
            listOf(ThemeMode.DARK, true, true, true),
            listOf(ThemeMode.SYSTEM, null, true, false),
        )
        assertEquals(ThemeMode.entries.toSet(), table.map { it[0] }.toSet(), "the table covers every mode")
        table.forEach { (mode, override, whenSystemDark, whenSystemLight) ->
            mode as ThemeMode
            assertEquals(override, mode.darkOverride, "$mode override")
            assertEquals(whenSystemDark, mode.isDark(systemDark = true), "$mode on dark system")
            assertEquals(whenSystemLight, mode.isDark(systemDark = false), "$mode on light system")
        }
    }

    @Test
    fun `the default follows the system`() {
        assertEquals(ThemeMode.SYSTEM, ThemeMode.DEFAULT)
        assertNull(ThemeMode.DEFAULT.darkOverride)
    }

    @Test
    fun `stored through the enum helpers it keeps the name and falls back to the default`() = runTest {
        // The key is the app's, so any key works.
        assertEquals(listOf("LIGHT", "DARK", "SYSTEM"), ThemeMode.entries.map { it.name })
        listOf("setting.theme.mode", "setting.display.theme", "setting.appearance.theme").forEach { key ->
            ThemeMode.entries.forEach { mode ->
                val storage = FakeStorage(saveVisibility = SaveVisibility.DEFERRED)
                storage.saveEnum(key, mode)
                assertEquals(listOf(PendingSave(key, mode.name)), storage.pendingSaves)
                storage.flushSaves()
                assertEquals(mode, storage.enumFlow(key, ThemeMode.DEFAULT).first())
            }
            assertEquals(ThemeMode.SYSTEM, FakeStorage().enumFlow(key, ThemeMode.DEFAULT).first())
            listOf("", "BOGUS", "light", "Dark", "dark", "system", "0", "1", "2", " DARK").forEach {
                val storage = FakeStorage(mapOf(key to it))
                assertEquals(ThemeMode.SYSTEM, storage.enumFlow(key, ThemeMode.DEFAULT).first(), "'$it'")
            }
        }
    }
}

package net.sigmabeta.sage.settings

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import net.sigmabeta.sage.storage.common.enumFlow
import net.sigmabeta.sage.storage.common.saveEnum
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
    fun `every stored name parses`() {
        assertEquals(ThemeMode.LIGHT, ThemeMode.fromStorageValue("LIGHT"))
        assertEquals(ThemeMode.DARK, ThemeMode.fromStorageValue("DARK"))
        assertEquals(ThemeMode.SYSTEM, ThemeMode.fromStorageValue("SYSTEM"))
    }

    @Test
    fun `missing, unknown and wrong-case values parse as the default`() {
        listOf(null, "", "BOGUS", "light", "Dark", "system", "0", "1", "2", " DARK").forEach {
            assertEquals(ThemeMode.SYSTEM, ThemeMode.fromStorageValue(it), "'$it'")
        }
    }

    @Test
    fun `stored through the enum helpers it keeps the name and falls back to the default`() = runTest {
        // Any key works: the apps use different ones for the same setting.
        listOf("setting.theme.mode", "setting.display.theme", "setting.appearance.theme").forEach { key ->
            ThemeMode.entries.forEach { mode ->
                val storage = MapStorage()
                storage.saveEnum(key, mode)
                assertEquals(mapOf(key to mode.name), storage.stored)
                assertEquals(mode, storage.enumFlow(key, ThemeMode.DEFAULT).first())
            }
            assertEquals(ThemeMode.SYSTEM, MapStorage().enumFlow(key, ThemeMode.DEFAULT).first())
            assertEquals(ThemeMode.SYSTEM, MapStorage(mapOf(key to "dark")).enumFlow(key, ThemeMode.DEFAULT).first())
        }
    }
}

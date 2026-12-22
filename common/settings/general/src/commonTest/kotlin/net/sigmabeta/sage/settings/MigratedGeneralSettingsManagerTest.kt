package net.sigmabeta.sage.settings

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import net.sigmabeta.sage.testing.FakeStorage
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** The one-time theme migration from an app's old key to SAGE's shared theme key. */
class MigratedGeneralSettingsManagerTest {
    private fun manager(storage: FakeStorage, legacyThemeKey: String = LEGACY_THEME_MODE_KEY) =
        migratedGeneralSettingsManager(storage, legacyThemeKey)

    @Test
    fun `a missing legacy and new key leaves the new key unset and reads the default`() = runTest {
        val storage = FakeStorage()
        val manager = manager(storage)

        assertEquals(ThemeMode.DEFAULT, manager.getThemeMode().first())
        assertNull(storage.raw(SAGE_THEME_MODE_KEY))
    }

    @Test
    fun `a stored legacy theme copies once to the new key`() = runTest {
        ThemeMode.entries.forEach { mode ->
            val storage = FakeStorage(mapOf(LEGACY_THEME_MODE_KEY to mode.name))
            val manager = manager(storage)

            assertEquals(mode, manager.getThemeMode().first(), mode.name)
            assertEquals(mode.name, storage.raw(SAGE_THEME_MODE_KEY), mode.name)
            assertEquals(mode.name, storage.raw(LEGACY_THEME_MODE_KEY), "legacy key is left in place")
        }
    }

    @Test
    fun `a value already on the new key wins over the legacy key`() = runTest {
        val storage = FakeStorage(
            mapOf(
                LEGACY_THEME_MODE_KEY to "DARK",
                SAGE_THEME_MODE_KEY to "LIGHT",
            ),
        )
        val manager = manager(storage)

        assertEquals(ThemeMode.LIGHT, manager.getThemeMode().first())
        assertEquals("LIGHT", storage.raw(SAGE_THEME_MODE_KEY))
    }

    @Test
    fun `an invalid legacy value is not copied`() = runTest {
        listOf("", "garbage", "dark", "Dark", "1", " DARK").forEach { stored ->
            val storage = FakeStorage(mapOf(LEGACY_THEME_MODE_KEY to stored))
            val manager = manager(storage)

            assertEquals(ThemeMode.DEFAULT, manager.getThemeMode().first(), "'$stored'")
            assertNull(storage.raw(SAGE_THEME_MODE_KEY), "'$stored'")
        }
    }

    @Test
    fun `writing the new key is seen by the flow and stops migration`() = runTest {
        val storage = FakeStorage(mapOf(LEGACY_THEME_MODE_KEY to "DARK"))
        val manager = manager(storage)
        assertEquals(ThemeMode.DARK, manager.getThemeMode().first())

        manager.setThemeMode(ThemeMode.LIGHT)
        assertEquals(ThemeMode.LIGHT, manager.getThemeMode().first())
        assertEquals("LIGHT", storage.raw(SAGE_THEME_MODE_KEY))
    }

    @Test
    fun `an invalid new key still wins over the legacy key`() = runTest {
        val storage = FakeStorage(
            mapOf(
                LEGACY_THEME_MODE_KEY to "DARK",
                SAGE_THEME_MODE_KEY to "BOGUS",
            ),
        )

        assertEquals(ThemeMode.DEFAULT, manager(storage).getThemeMode().first())
        assertEquals("BOGUS", storage.raw(SAGE_THEME_MODE_KEY))
    }

    @Test
    fun `the legacy key is a parameter`() = runTest {
        val storage = FakeStorage(mapOf("setting.custom.theme" to "DARK"))
        val manager = manager(storage, legacyThemeKey = "setting.custom.theme")

        assertEquals(ThemeMode.DARK, manager.getThemeMode().first())
        assertEquals("DARK", storage.raw(SAGE_THEME_MODE_KEY))
    }

    @Test
    fun `other general settings pass through untouched`() = runTest {
        val storage = FakeStorage(mapOf("setting.general.screen" to "false"))
        val manager = manager(storage)

        assertEquals(false, manager.getKeepScreenOn().first())
        manager.setNeedsAutoMigrate(false)
        assertEquals("false", storage.raw("setting.general.automigrate"))
    }

    private companion object {
        const val LEGACY_THEME_MODE_KEY = "setting.theme.mode"
        const val SAGE_THEME_MODE_KEY = "setting.general.theme"
    }
}

package net.sigmabeta.sage.settings

import kotlinx.coroutines.flow.Flow
import net.sigmabeta.sage.storage.common.Storage
import net.sigmabeta.sage.storage.common.booleanFlow
import net.sigmabeta.sage.storage.common.enumFlow
import net.sigmabeta.sage.storage.common.saveBoolean
import net.sigmabeta.sage.storage.common.saveEnum

class GeneralSettingsManager(
    private val storage: Storage
) {
    fun getKeepScreenOn() = getBoolean(SETTING_KEEP_SCREEN_ON, true)

    fun setKeepScreenOn(value: Boolean) = setBoolean(SETTING_KEEP_SCREEN_ON, value)

    fun getNeedsAutoMigrate() = getBoolean(SETTING_NEEDS_AUTO_MIGRATE, true)

    fun setNeedsAutoMigrate(value: Boolean) = setBoolean(SETTING_NEEDS_AUTO_MIGRATE, value)

    /**
     * The shared theme mode. The shared settings screen's Theme dropdown reads this.
     *
     * The value is stored as the [ThemeMode] entry name under [SETTING_THEME_MODE]; a missing or
     * unknown value reads as [ThemeMode.DEFAULT].
     */
    fun getThemeMode(): Flow<ThemeMode> = storage.enumFlow(SETTING_THEME_MODE, ThemeMode.DEFAULT)

    /**
     * Saves [mode] for the shared settings screen's Theme dropdown as the [ThemeMode] entry name
     * under [SETTING_THEME_MODE].
     */
    fun setThemeMode(mode: ThemeMode) = storage.saveEnum(SETTING_THEME_MODE, mode)

    private fun setBoolean(key: String, value: Boolean) = storage.saveBoolean(key, value)

    private fun getBoolean(key: String, default: Boolean) = storage.booleanFlow(key, default)

    companion object {
        private const val SETTING_KEEP_SCREEN_ON = "setting.general.screen"
        private const val SETTING_NEEDS_AUTO_MIGRATE = "setting.general.automigrate"
        internal const val SETTING_THEME_MODE = "setting.general.theme"
    }
}

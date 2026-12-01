package net.sigmabeta.sage.settings

import net.sigmabeta.sage.storage.common.Storage
import net.sigmabeta.sage.storage.common.booleanFlow
import net.sigmabeta.sage.storage.common.saveBoolean

class GeneralSettingsManager(
    private val storage: Storage
) {
    fun getKeepScreenOn() = getBoolean(SETTING_KEEP_SCREEN_ON, true)

    fun setKeepScreenOn(value: Boolean) = setBoolean(SETTING_KEEP_SCREEN_ON, value)

    fun getNeedsAutoMigrate() = getBoolean(SETTING_NEEDS_AUTO_MIGRATE, true)

    fun setNeedsAutoMigrate(value: Boolean) = setBoolean(SETTING_NEEDS_AUTO_MIGRATE, value)

    private fun setBoolean(key: String, value: Boolean) = storage.saveBoolean(key, value)

    private fun getBoolean(key: String, default: Boolean) = storage.booleanFlow(key, default)

    companion object {
        private const val SETTING_KEEP_SCREEN_ON = "setting.general.screen"
        private const val SETTING_NEEDS_AUTO_MIGRATE = "setting.general.automigrate"
    }
}

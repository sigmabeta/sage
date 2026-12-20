package net.sigmabeta.sage.settings

import net.sigmabeta.sage.storage.common.Storage
import net.sigmabeta.sage.storage.common.booleanFlow
import net.sigmabeta.sage.storage.common.saveBoolean

class DebugSettingsManager(
    private val storage: Storage
) {
    fun getShouldShowDebug() = getBoolean(SETTING_SHOW_DEBUG_OPTIONS, false)

    fun setShouldShowDebug(value: Boolean) = setBoolean(SETTING_SHOW_DEBUG_OPTIONS, value)

    fun getShouldUseFakeApi() = getBoolean(SETTING_USE_FAKE_API, false)

    fun setShouldUseFakeApi(value: Boolean) = setBoolean(SETTING_USE_FAKE_API, value)

    fun getShouldDelay() = getBoolean(SETTING_DELAY_LOADING_OPS, false)

    fun setShouldDelay(value: Boolean) = setBoolean(SETTING_DELAY_LOADING_OPS, value)

    fun getShouldShowSnackbars() = getBoolean(SETTING_NAV_SHOW_SNACKBARS, false)

    fun setShouldShowSnackbars(value: Boolean) = setBoolean(SETTING_NAV_SHOW_SNACKBARS, value)

    fun getShouldShowRenderOverlay() = getBoolean(SETTING_SHOW_RENDER_OVERLAY, false)

    fun setShouldShowRenderOverlay(value: Boolean) = setBoolean(SETTING_SHOW_RENDER_OVERLAY, value)

    fun getShouldShowListItemOverlay() = getBoolean(SETTING_SHOW_LIST_ITEM_OVERLAY, false)

    fun setShouldShowListItemOverlay(value: Boolean) = setBoolean(SETTING_SHOW_LIST_ITEM_OVERLAY, value)

    private fun setBoolean(key: String, value: Boolean) = storage.saveBoolean(key, value)

    private fun getBoolean(key: String, default: Boolean) = storage.booleanFlow(key, default)

    companion object {
        private const val SETTING_SHOW_DEBUG_OPTIONS = "setting.debug.visible"
        private const val SETTING_DELAY_LOADING_OPS = "setting.debug.delay"
        private const val SETTING_USE_FAKE_API = "setting.debug.fake"
        private const val SETTING_NAV_SHOW_SNACKBARS = "setting.debug.nav.snackbars"
        private const val SETTING_SHOW_RENDER_OVERLAY = "setting.debug.render.overlay"
        private const val SETTING_SHOW_LIST_ITEM_OVERLAY = "setting.debug.listitem.overlay"
    }
}

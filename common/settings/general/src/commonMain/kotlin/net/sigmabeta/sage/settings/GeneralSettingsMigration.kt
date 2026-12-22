package net.sigmabeta.sage.settings

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import net.sigmabeta.sage.storage.common.Storage

/**
 * A [GeneralSettingsManager] whose theme mode is copied once from the app's old
 * [legacyThemeKey] into `setting.general.theme` on first read. The new key always wins: a
 * value already stored there, valid or not, is left alone. An invalid legacy value is not
 * copied, and the legacy key is left in place.
 *
 * The legacy value must be a [ThemeMode] entry name (`LIGHT`, `DARK`, `SYSTEM`).
 *
 * Limit: finding the new key unset and saving the legacy value are separate steps, not one
 * transaction. A theme the user chooses between the two could be overwritten by the legacy value.
 */
fun migratedGeneralSettingsManager(storage: Storage, legacyThemeKey: String): GeneralSettingsManager =
    GeneralSettingsManager(ThemeMigrationStorage(storage, legacyThemeKey))

/**
 * Copies the stored legacy theme mode into [GeneralSettingsManager.SETTING_THEME_MODE] lazily
 * when that key is still unset, without blocking: the copy runs when the theme flow is first
 * collected, on whatever dispatcher the collector uses.
 */
internal class ThemeMigrationStorage(
    private val delegate: Storage,
    private val legacyThemeKey: String,
) : Storage by delegate {
    override fun savedStringFlow(key: String): Flow<String?> {
        if (key != GeneralSettingsManager.SETTING_THEME_MODE) return delegate.savedStringFlow(key)
        return flow {
            val legacy = delegate.savedStringFlow(legacyThemeKey).first()?.takeIf(::isValidThemeMode)
            var migratedLegacy: String? = null
            delegate.savedStringFlow(GeneralSettingsManager.SETTING_THEME_MODE).collect { current ->
                when {
                    current != null -> {
                        migratedLegacy = null
                        emit(current)
                    }

                    migratedLegacy != null -> emit(migratedLegacy)

                    legacy != null -> {
                        delegate.saveString(GeneralSettingsManager.SETTING_THEME_MODE, legacy)
                        migratedLegacy = legacy
                        emit(legacy)
                    }

                    else -> emit(null)
                }
            }
        }.distinctUntilChanged()
    }

    private fun isValidThemeMode(stored: String): Boolean = ThemeMode.entries.any { it.name == stored }
}

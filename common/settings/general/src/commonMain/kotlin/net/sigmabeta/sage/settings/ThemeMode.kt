package net.sigmabeta.sage.settings

/**
 * The app theme a user picks: [LIGHT] or [DARK] pins that scheme, [SYSTEM] follows the OS.
 *
 * [GeneralSettingsManager.getThemeMode] / [GeneralSettingsManager.setThemeMode] own it, storing
 * the entry [name] under `setting.general.theme`; a missing or unknown value reads as
 * [ThemeMode.DEFAULT].
 */
enum class ThemeMode {
    LIGHT,
    DARK,
    SYSTEM,
    ;

    /** True pins dark, false pins light and null follows the system setting. */
    val darkOverride: Boolean?
        get() = when (this) {
            LIGHT -> false
            DARK -> true
            SYSTEM -> null
        }

    /** Whether this choice renders dark when the system's own setting is [systemDark]. */
    fun isDark(systemDark: Boolean): Boolean = darkOverride ?: systemDark

    companion object {
        val DEFAULT: ThemeMode = SYSTEM
    }
}

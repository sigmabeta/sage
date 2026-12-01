package net.sigmabeta.sage.settings

/**
 * The app theme a user picks: [LIGHT] or [DARK] pins that scheme, [SYSTEM] follows the OS.
 *
 * Persist it by [name] under a key of the app's choosing, with
 * [net.sigmabeta.sage.storage.common.enumFlow] and [net.sigmabeta.sage.storage.common.saveEnum],
 * or parse stored text with [fromStorageValue].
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

        /** Parses stored [value], which is exactly an entry's name, falling back to [DEFAULT]. */
        fun fromStorageValue(value: String?): ThemeMode = entries.firstOrNull { it.name == value } ?: DEFAULT
    }
}

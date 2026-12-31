package net.sigmabeta.sage.ui.themes

import android.app.UiModeManager

/** The app's theme choice and what to tell the system about it. True is dark, false light, null follows the system. */
internal class ThemeChoice {
    private var darkTheme: Boolean? = null

    /**
     * Takes the app's choice. Returns the [UiModeManager] night mode to hand to the system, or null when the choice
     * did not change and there is nothing to do.
     *
     * It starts as "follow the system", so a first null changes nothing. Apps send that null before their stored
     * setting has loaded, and passing it on would undo a night mode kept from the last run, only for the stored
     * setting to bring it back: two configuration changes and a flicker on every launch.
     */
    fun change(darkTheme: Boolean?): Int? {
        if (this.darkTheme == darkTheme) return null
        this.darkTheme = darkTheme
        return when (darkTheme) {
            true -> UiModeManager.MODE_NIGHT_YES
            false -> UiModeManager.MODE_NIGHT_NO
            null -> UiModeManager.MODE_NIGHT_AUTO
        }
    }

    /** Whether to draw dark, given whether the current configuration is. */
    fun isDark(configurationIsDark: Boolean): Boolean = darkTheme ?: configurationIsDark
}

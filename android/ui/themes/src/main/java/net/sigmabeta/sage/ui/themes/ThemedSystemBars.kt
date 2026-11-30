package net.sigmabeta.sage.ui.themes

import android.content.res.Configuration
import android.graphics.Color
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge

/**
 * Draws [activity] edge-to-edge with system bar icons that contrast with the *app's* theme.
 *
 * A bare `enableEdgeToEdge()` follows the system's dark mode, so an app whose own theme setting
 * differs gets dark icons on a dark background (or the reverse). Call [enable] from `onCreate` and
 * [setDarkTheme] whenever the app's theme choice changes.
 */
class ThemedSystemBars(private val activity: ComponentActivity) {
    private var darkTheme: Boolean? = null

    // enableEdgeToEdge keeps the styles from its *first* call for configuration changes, so the
    // lambdas have to read the current choice rather than capture it.
    private val statusBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { isDark() }
    private val navigationBarStyle = SystemBarStyle.auto(LIGHT_SCRIM, DARK_SCRIM) { isDark() }

    fun enable() = activity.enableEdgeToEdge(statusBarStyle, navigationBarStyle)

    /** True pins dark, false pins light, and null follows the system setting. */
    fun setDarkTheme(darkTheme: Boolean?) {
        if (this.darkTheme == darkTheme) return
        this.darkTheme = darkTheme
        enable()
    }

    private fun isDark() = darkTheme ?: activity.isSystemInNightMode()

    private companion object {
        // androidx.activity's own default scrims (API 28 and below), which it doesn't expose.
        val LIGHT_SCRIM = Color.argb(0xe6, 0xFF, 0xFF, 0xFF)
        val DARK_SCRIM = Color.argb(0x80, 0x1b, 0x1b, 0x1b)
    }
}

private fun ComponentActivity.isSystemInNightMode() =
    (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES

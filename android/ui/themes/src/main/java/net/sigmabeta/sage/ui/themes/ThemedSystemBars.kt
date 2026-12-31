package net.sigmabeta.sage.ui.themes

import android.app.UiModeManager
import android.content.res.Configuration
import android.graphics.Color
import android.os.Build
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.core.graphics.drawable.toDrawable
import net.sigmabeta.sage.themes.R

/**
 * Draws [activity] edge-to-edge, with system bar icons and a window background that match the *app's* theme.
 *
 * A bare `enableEdgeToEdge()` follows the system's dark mode, so an app whose own theme setting
 * differs gets dark icons on a dark background (or the reverse). Call [enable] from `onCreate` and
 * [setDarkTheme] whenever the app's theme choice changes.
 *
 * The window background is `sage_launch_background`, resolved for the app's choice. On API 31 and up the choice is
 * also handed to the system, which keeps it and draws the next launch window with it. Below that the launch window
 * follows the system's dark mode.
 */
class ThemedSystemBars(private val activity: ComponentActivity) {
    private val choice = ThemeChoice()
    private var isListening = false

    // enableEdgeToEdge keeps the styles from its *first* call for configuration changes, so the
    // lambdas have to read the current choice rather than capture it.
    private val statusBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { isDark() }
    private val navigationBarStyle = SystemBarStyle.auto(LIGHT_SCRIM, DARK_SCRIM) { isDark() }

    fun enable() {
        applyTheme()
        if (!isListening) {
            isListening = true
            // The Activity isn't recreated, so nothing else resolves the background again. This also covers a return
            // to "follow the system": the configuration still has the pinned mode until this change arrives.
            // androidx re-applies the bars itself, but from a view, which hears nothing until the window is attached.
            activity.addOnConfigurationChangedListener { applyTheme() }
        }
    }

    /** True pins dark, false pins light, and null follows the system setting. */
    fun setDarkTheme(darkTheme: Boolean?) {
        val nightMode = choice.change(darkTheme) ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            activity.getSystemService(UiModeManager::class.java).setApplicationNightMode(nightMode)
        }
        enable()
    }

    private fun applyTheme() {
        activity.enableEdgeToEdge(statusBarStyle, navigationBarStyle)
        activity.window.setBackgroundDrawable(launchBackground().toDrawable())
    }

    /** The colour for the app's choice, which the Activity's own configuration may not match. */
    private fun launchBackground(): Int {
        val night = if (isDark()) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO
        val current = activity.resources.configuration.uiMode
        val override = Configuration().apply {
            uiMode = (current and Configuration.UI_MODE_NIGHT_MASK.inv()) or night
        }
        return activity.createConfigurationContext(override).getColor(R.color.sage_launch_background)
    }

    private fun isDark() = choice.isDark(configurationIsDark = activity.isConfigurationDark())

    private companion object {
        // androidx.activity's own default scrims (API 28 and below), which it doesn't expose.
        val LIGHT_SCRIM = Color.argb(0xe6, 0xFF, 0xFF, 0xFF)
        val DARK_SCRIM = Color.argb(0x80, 0x1b, 0x1b, 0x1b)
    }
}

private fun ComponentActivity.isConfigurationDark() =
    (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES

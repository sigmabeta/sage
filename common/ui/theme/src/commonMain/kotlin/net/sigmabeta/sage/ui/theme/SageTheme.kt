package net.sigmabeta.sage.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable

/**
 * Applies the Material 3 [MaterialTheme] for a SAGE app on every platform.
 *
 * [darkTheme] picks the colour scheme: `true` pins [darkColors], `false` pins [lightColors], and
 * `null` (the default) follows the system setting. [typography] is applied unchanged, so a theme
 * built with [net.sigmabeta.sage.ui.typography.sageTypography] reaches every Material component.
 *
 * The wrapper sets only `MaterialTheme`'s colour scheme and typography. Composition locals the
 * content needs (for example a ripple configuration or swapped colour roles) stay in [content].
 */
@Composable
fun SageTheme(
    lightColors: ColorScheme = lightColorScheme(),
    darkColors: ColorScheme = darkColorScheme(),
    typography: Typography,
    darkTheme: Boolean? = null,
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = sageColorScheme(lightColors, darkColors, darkTheme, isSystemInDarkTheme()),
        typography = typography,
        content = content,
    )
}

/**
 * Applies one fixed [colorScheme] and [typography], for a caller that has already chosen the
 * scheme or for a surface that never switches between light and dark.
 */
@Composable
fun SageTheme(
    colorScheme: ColorScheme,
    typography: Typography,
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = colorScheme,
        typography = typography,
        content = content,
    )
}

/**
 * Applies [menuColors] and [typography] to a menu or other fixed-scheme surface.
 */
@Composable
fun SageThemeMenu(
    menuColors: ColorScheme,
    typography: Typography,
    content: @Composable () -> Unit,
) {
    SageTheme(
        colorScheme = menuColors,
        typography = typography,
        content = content,
    )
}

internal fun sageColorScheme(
    lightColors: ColorScheme,
    darkColors: ColorScheme,
    darkTheme: Boolean?,
    systemInDarkTheme: Boolean,
): ColorScheme = if (darkTheme ?: systemInDarkTheme) darkColors else lightColors

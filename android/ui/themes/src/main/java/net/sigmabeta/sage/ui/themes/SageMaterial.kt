package net.sigmabeta.sage.ui.themes

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import net.sigmabeta.sage.ui.theme.SageTheme
import net.sigmabeta.sage.ui.theme.SageThemeMenu

@Composable
fun SageMaterial(
    lightColors: ColorScheme,
    darkColors: ColorScheme,
    typography: Typography,
    forceDark: Boolean = false,
    content: @Composable () -> Unit,
) {
    SageTheme(
        lightColors = lightColors,
        darkColors = darkColors,
        typography = typography,
        darkTheme = if (forceDark) true else null,
        content = content,
    )
}

@Composable
fun SageMaterialMenu(
    menuColors: ColorScheme,
    typography: Typography,
    content: @Composable () -> Unit,
) {
    SageThemeMenu(
        menuColors = menuColors,
        typography = typography,
        content = content,
    )
}

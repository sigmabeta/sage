package net.sigmabeta.sage.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.sp
import kotlin.test.Test
import kotlin.test.assertSame

@OptIn(ExperimentalTestApi::class)
class SageThemeTest {
    private val lightColors: ColorScheme = lightColorScheme(primary = Color.Blue)
    private val darkColors: ColorScheme = darkColorScheme(primary = Color.Red)
    private val menuColors: ColorScheme = lightColorScheme(primary = Color.Green)
    private val typography = Typography(
        bodyLarge = TextStyle(fontSize = 19.sp, lineHeight = 27.sp),
    )

    @Test
    fun `scheme selection honors explicit choices and follows the system only when unset`() {
        val cases: List<Triple<Boolean?, Boolean, ColorScheme>> = listOf(
            Triple(true, false, darkColors),
            Triple(false, true, lightColors),
            Triple(null, true, darkColors),
            Triple(null, false, lightColors),
        )

        cases.forEach { (darkTheme, systemInDarkTheme, expected) ->
            assertSame(
                expected,
                sageColorScheme(lightColors, darkColors, darkTheme, systemInDarkTheme),
                "darkTheme=$darkTheme, systemInDarkTheme=$systemInDarkTheme",
            )
        }
    }

    @Test
    fun `dark choice applies the dark colors and the caller typography`() = runComposeUiTest {
        var appliedColors: ColorScheme? = null
        var appliedTypography: Typography? = null
        setContent {
            SageTheme(
                lightColors = lightColors,
                darkColors = darkColors,
                typography = typography,
                darkTheme = true,
            ) {
                appliedColors = MaterialTheme.colorScheme
                appliedTypography = MaterialTheme.typography
            }
        }
        waitForIdle()

        assertSame(darkColors, appliedColors)
        assertSame(typography, appliedTypography)
    }

    @Test
    fun `light choice applies the light colors and the caller typography`() = runComposeUiTest {
        var appliedColors: ColorScheme? = null
        var appliedTypography: Typography? = null
        setContent {
            SageTheme(
                lightColors = lightColors,
                darkColors = darkColors,
                typography = typography,
                darkTheme = false,
            ) {
                appliedColors = MaterialTheme.colorScheme
                appliedTypography = MaterialTheme.typography
            }
        }
        waitForIdle()

        assertSame(lightColors, appliedColors)
        assertSame(typography, appliedTypography)
    }

    @Test
    fun `unset dark choice follows the system setting`() = runComposeUiTest {
        var systemInDarkTheme = false
        var appliedColors: ColorScheme? = null
        setContent {
            systemInDarkTheme = isSystemInDarkTheme()
            SageTheme(
                lightColors = lightColors,
                darkColors = darkColors,
                typography = typography,
            ) {
                appliedColors = MaterialTheme.colorScheme
            }
        }
        waitForIdle()

        assertSame(if (systemInDarkTheme) darkColors else lightColors, appliedColors)
    }

    @Test
    fun `fixed-scheme overload applies its color scheme and typography`() = runComposeUiTest {
        var appliedColors: ColorScheme? = null
        var appliedTypography: Typography? = null
        setContent {
            SageTheme(colorScheme = menuColors, typography = typography) {
                appliedColors = MaterialTheme.colorScheme
                appliedTypography = MaterialTheme.typography
            }
        }
        waitForIdle()

        assertSame(menuColors, appliedColors)
        assertSame(typography, appliedTypography)
    }

    @Test
    fun `menu overload applies its menu colors and typography`() = runComposeUiTest {
        var appliedColors: ColorScheme? = null
        var appliedTypography: Typography? = null
        setContent {
            SageThemeMenu(menuColors = menuColors, typography = typography) {
                appliedColors = MaterialTheme.colorScheme
                appliedTypography = MaterialTheme.typography
            }
        }
        waitForIdle()

        assertSame(menuColors, appliedColors)
        assertSame(typography, appliedTypography)
    }
}

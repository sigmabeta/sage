package net.sigmabeta.sage.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.v2.runComposeUiTest
import kotlin.math.max
import kotlin.math.min
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class SageStatusColorsTest {
    private val light = lightColorScheme()
    private val dark = darkColorScheme()
    private val typography = Typography()
    private val custom = SageStatusColors(
        positive = Color(0xFF112233),
        caution = Color(0xFF445566),
        negative = Color(0xFF778899),
        muted = Color(0xFFAABBCC),
    )

    private fun contrast(first: Color, second: Color): Float {
        val lighter = max(first.luminance(), second.luminance())
        val darker = min(first.luminance(), second.luminance())
        return (lighter + 0.05f) / (darker + 0.05f)
    }

    @Test
    fun `defaults take error and outline from the scheme and differ between light and dark`() {
        val lightDefaults = defaultSageStatusColors(light)
        assertEquals(light.error, lightDefaults.negative)
        assertEquals(light.outline, lightDefaults.muted)

        val darkDefaults = defaultSageStatusColors(dark)
        assertEquals(dark.error, darkDefaults.negative)
        assertEquals(dark.outline, darkDefaults.muted)

        assertNotEquals(lightDefaults.positive, darkDefaults.positive)
        assertNotEquals(lightDefaults.caution, darkDefaults.caution)
    }

    @Test
    fun `every default status colour meets non-text contrast on its scheme surfaces`() {
        listOf(light, dark).forEach { scheme ->
            val colors = defaultSageStatusColors(scheme)
            val statuses = linkedMapOf(
                "positive" to colors.positive,
                "caution" to colors.caution,
                "negative" to colors.negative,
                "muted" to colors.muted,
            )
            listOf(
                "surface" to scheme.surface,
                "surfaceContainer" to scheme.surfaceContainer,
            ).forEach { (surfaceName, surface) ->
                statuses.forEach { (name, color) ->
                    val ratio = contrast(color, surface)
                    assertTrue(ratio >= 3f, "$name contrast $ratio against $surfaceName")
                }
            }
        }
    }

    @Test
    fun `light and dark theme overload provides the defaults for the chosen scheme`() = runComposeUiTest {
        var applied: SageStatusColors? = null
        setContent {
            SageTheme(
                lightColors = light,
                darkColors = dark,
                typography = typography,
                darkTheme = true,
            ) {
                applied = sageStatusColors()
            }
        }
        waitForIdle()

        assertEquals(defaultSageStatusColors(dark), applied)
    }

    @Test
    fun `light and dark theme overload provides custom status colours`() = runComposeUiTest {
        var applied: SageStatusColors? = null
        setContent {
            SageTheme(
                lightColors = light,
                darkColors = dark,
                typography = typography,
                darkTheme = false,
                statusColors = custom,
            ) {
                applied = sageStatusColors()
            }
        }
        waitForIdle()

        assertSame(custom, applied)
    }

    @Test
    fun `fixed scheme overload provides defaults and custom status colours`() = runComposeUiTest {
        var defaults: SageStatusColors? = null
        var supplied: SageStatusColors? = null
        setContent {
            SageTheme(colorScheme = dark, typography = typography) {
                defaults = sageStatusColors()
            }
            SageTheme(colorScheme = light, typography = typography, statusColors = custom) {
                supplied = sageStatusColors()
            }
        }
        waitForIdle()

        assertEquals(defaultSageStatusColors(dark), defaults)
        assertSame(custom, supplied)
    }

    @Test
    fun `menu overload provides defaults and custom status colours`() = runComposeUiTest {
        var defaults: SageStatusColors? = null
        var supplied: SageStatusColors? = null
        setContent {
            SageThemeMenu(menuColors = light, typography = typography) {
                defaults = sageStatusColors()
            }
            SageThemeMenu(menuColors = dark, typography = typography, statusColors = custom) {
                supplied = sageStatusColors()
            }
        }
        waitForIdle()

        assertEquals(defaultSageStatusColors(light), defaults)
        assertSame(custom, supplied)
    }

    @Test
    fun `provider supplies status colours directly`() = runComposeUiTest {
        var applied: SageStatusColors? = null
        setContent {
            ProvideSageStatusColors(custom) {
                applied = sageStatusColors()
            }
        }
        waitForIdle()

        assertSame(custom, applied)
    }

    @Test
    fun `accessor falls back to the Material scheme defaults outside SageTheme`() = runComposeUiTest {
        var applied: SageStatusColors? = null
        setContent {
            MaterialTheme(colorScheme = dark, typography = typography) {
                applied = sageStatusColors()
            }
        }
        waitForIdle()

        assertEquals(defaultSageStatusColors(dark), applied)
    }
}

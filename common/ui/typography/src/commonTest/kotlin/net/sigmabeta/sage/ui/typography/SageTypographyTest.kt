package net.sigmabeta.sage.ui.typography

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotSame

/**
 * One row of the type scale as two existing apps build it today. The literals are copied from
 * those apps' own type-scale token files and builders, not from this module.
 */
private data class Slot(
    val name: String,
    val size: Float,
    val lineHeight: Float,
    val tracking: Float,
    val weight: FontWeight,
    val brand: Boolean,
    val pick: (Typography) -> TextStyle,
)

private val regular = FontWeight.Normal
private val medium = FontWeight.Medium

private val slots = listOf(
    Slot("displayLarge", 57f, 64f, -0.2f, regular, true) { it.displayLarge },
    Slot("displayMedium", 45f, 52f, 0.0f, regular, true) { it.displayMedium },
    Slot("displaySmall", 36f, 44f, 0.0f, regular, true) { it.displaySmall },
    Slot("headlineLarge", 32f, 40f, 0.0f, regular, true) { it.headlineLarge },
    Slot("headlineMedium", 28f, 36f, 0.0f, regular, true) { it.headlineMedium },
    Slot("headlineSmall", 24f, 32f, 0.0f, regular, true) { it.headlineSmall },
    Slot("titleLarge", 22f, 28f, 0.0f, regular, true) { it.titleLarge },
    Slot("titleMedium", 16f, 24f, 0.2f, medium, false) { it.titleMedium },
    Slot("titleSmall", 14f, 20f, 0.1f, medium, false) { it.titleSmall },
    Slot("bodyLarge", 16f, 24f, 0.5f, regular, false) { it.bodyLarge },
    Slot("bodyMedium", 14f, 20f, 0.2f, regular, false) { it.bodyMedium },
    Slot("bodySmall", 12f, 16f, 0.4f, regular, false) { it.bodySmall },
    Slot("labelLarge", 14f, 20f, 0.1f, medium, false) { it.labelLarge },
    Slot("labelMedium", 12f, 16f, 0.5f, medium, false) { it.labelMedium },
    Slot("labelSmall", 11f, 16f, 0.5f, medium, false) { it.labelSmall },
)

private val brandFamily = FontFamily.Cursive
private val plainFamily = FontFamily.SansSerif

class SageTypographyTest {
    @Test
    fun atScaleOneEverySlotMatchesTheAppScale() {
        val built = sageTypography(brand = brandFamily, plain = plainFamily)

        slots.forEach { slot ->
            val style = slot.pick(built)
            val family = if (slot.brand) brandFamily else plainFamily
            assertEquals(slot.size.sp, style.fontSize, "${slot.name} size")
            assertEquals(slot.lineHeight.sp, style.lineHeight, "${slot.name} line height")
            assertEquals(slot.tracking.sp, style.letterSpacing, "${slot.name} tracking")
            assertEquals(slot.weight, style.fontWeight, "${slot.name} weight")
            assertEquals(family, style.fontFamily, "${slot.name} family")
            assertEquals(TextStyle.Default.lineHeightStyle, style.lineHeightStyle, "${slot.name} lineHeightStyle")
            assertEquals(expectedPlatformStyle(), style.platformStyle, "${slot.name} platformStyle")
        }
    }

    @Test
    fun theScaleMultipliesSizeAndLineHeightButNothingElse() {
        listOf(0.85f, 1.15f, 2f).forEach { scale ->
            val built = sageTypography(brand = brandFamily, plain = plainFamily, scale = scale)

            slots.forEach { slot ->
                val style = slot.pick(built)
                val family = if (slot.brand) brandFamily else plainFamily
                assertEquals((slot.size * scale).sp, style.fontSize, "${slot.name} size at $scale")
                assertEquals((slot.lineHeight * scale).sp, style.lineHeight, "${slot.name} line height at $scale")
                assertEquals(slot.tracking.sp, style.letterSpacing, "${slot.name} tracking at $scale")
                assertEquals(slot.weight, style.fontWeight, "${slot.name} weight at $scale")
                assertEquals(family, style.fontFamily, "${slot.name} family at $scale")
            }
        }
    }

    @Test
    fun anAppSuppliedBaseIsUsedInPlaceOfTheDefaultScale() {
        // How the sample app builds its type scale by hand: Material's own defaults in one family.
        val family = FontFamily.Monospace
        val defaults = Typography()
        val expected = listOf(
            defaults.displayLarge, defaults.displayMedium, defaults.displaySmall,
            defaults.headlineLarge, defaults.headlineMedium, defaults.headlineSmall,
            defaults.titleLarge, defaults.titleMedium, defaults.titleSmall,
            defaults.bodyLarge, defaults.bodyMedium, defaults.bodySmall,
            defaults.labelLarge, defaults.labelMedium, defaults.labelSmall,
        ).map { it.copy(fontFamily = family) }

        val built = sageTypography(brand = family, plain = family, base = defaults)

        val actual = slots.map { it.pick(built) }
        assertEquals(expected, actual)
    }

    @Test
    fun aBaseIsScaledLikeTheDefaultScale() {
        val defaults = Typography()

        val built = sageTypography(brand = brandFamily, plain = plainFamily, scale = 1.15f, base = defaults)

        assertEquals(defaults.bodyLarge.fontSize * 1.15f, built.bodyLarge.fontSize)
        assertEquals(defaults.bodyLarge.lineHeight * 1.15f, built.bodyLarge.lineHeight)
        assertEquals(defaults.bodyLarge.letterSpacing, built.bodyLarge.letterSpacing)
        assertEquals(plainFamily, built.bodyLarge.fontFamily)
        assertEquals(brandFamily, built.displayLarge.fontFamily)
    }

    @Test
    fun eachCallBuildsItsOwnTypography() {
        val first = sageTypography(brand = brandFamily, plain = plainFamily)
        val second = sageTypography(brand = brandFamily, plain = plainFamily)

        assertNotSame(first, second)
        assertEquals(first, second)
    }

    /** An app whose large title has always had a 20sp line height keeps it by copying that one slot. */
    @Test
    fun anAppKeepsItsOwnSlotByCopyingIt() {
        val shared = sageTypography(brand = brandFamily, plain = plainFamily)

        val own = shared.copy(titleLarge = shared.titleLarge.copy(lineHeight = 20.sp))

        assertEquals(20.sp, own.titleLarge.lineHeight)
        assertEquals(22.sp, own.titleLarge.fontSize)
        assertEquals(brandFamily, own.titleLarge.fontFamily)
        slots.filter { it.name != "titleLarge" }.forEach { slot ->
            assertEquals(slot.pick(shared), slot.pick(own), slot.name)
        }
    }
}

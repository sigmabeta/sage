package net.sigmabeta.sage.ui.typography

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.isSpecified
import androidx.compose.ui.unit.sp

/**
 * Builds a Material 3 [Typography] from SAGE's shared type scale.
 *
 * Display, headline and large-title slots are set in [brand]; every other slot in [plain].
 * Fonts stay with the caller, so the scale itself carries no font resources.
 *
 * [scale] multiplies each slot's font size and line height (a user-facing font scale). Tracking,
 * weight and family are left alone.
 *
 * Pass [base] to take the slots' styles from your own [Typography] instead of the shared scale;
 * [brand], [plain] and [scale] are applied to it the same way.
 */
fun sageTypography(
    brand: FontFamily,
    plain: FontFamily,
    scale: Float = 1f,
    base: Typography? = null,
): Typography {
    val source = base ?: SageTypeScale.typography()
    fun TextStyle.fit(family: FontFamily) = copy(
        fontFamily = family,
        fontSize = fontSize.scaled(scale),
        lineHeight = lineHeight.scaled(scale),
    )
    return Typography(
        displayLarge = source.displayLarge.fit(brand),
        displayMedium = source.displayMedium.fit(brand),
        displaySmall = source.displaySmall.fit(brand),
        headlineLarge = source.headlineLarge.fit(brand),
        headlineMedium = source.headlineMedium.fit(brand),
        headlineSmall = source.headlineSmall.fit(brand),
        titleLarge = source.titleLarge.fit(brand),
        titleMedium = source.titleMedium.fit(plain),
        titleSmall = source.titleSmall.fit(plain),
        bodyLarge = source.bodyLarge.fit(plain),
        bodyMedium = source.bodyMedium.fit(plain),
        bodySmall = source.bodySmall.fit(plain),
        labelLarge = source.labelLarge.fit(plain),
        labelMedium = source.labelMedium.fit(plain),
        labelSmall = source.labelSmall.fit(plain),
    )
}

private fun TextUnit.scaled(scale: Float): TextUnit = if (isSpecified) this * scale else this

/** The shared scale: size, line height and tracking in sp, and weight, per Material slot. */
private object SageTypeScale {
    private val regular = FontWeight.Normal
    private val medium = FontWeight.Medium

    private fun style(size: Float, lineHeight: Float, tracking: Float, weight: FontWeight): TextStyle =
        defaultTextStyle().copy(
            fontWeight = weight,
            fontSize = size.sp,
            lineHeight = lineHeight.sp,
            letterSpacing = tracking.sp,
        )

    @Suppress("MagicNumber")
    fun typography() = Typography(
        displayLarge = style(57f, 64f, -0.2f, regular),
        displayMedium = style(45f, 52f, 0.0f, regular),
        displaySmall = style(36f, 44f, 0.0f, regular),
        headlineLarge = style(32f, 40f, 0.0f, regular),
        headlineMedium = style(28f, 36f, 0.0f, regular),
        headlineSmall = style(24f, 32f, 0.0f, regular),
        titleLarge = style(22f, 28f, 0.0f, regular),
        titleMedium = style(16f, 24f, 0.2f, medium),
        titleSmall = style(14f, 20f, 0.1f, medium),
        bodyLarge = style(16f, 24f, 0.5f, regular),
        bodyMedium = style(14f, 20f, 0.2f, regular),
        bodySmall = style(12f, 16f, 0.4f, regular),
        labelLarge = style(14f, 20f, 0.1f, medium),
        labelMedium = style(12f, 16f, 0.5f, medium),
        labelSmall = style(11f, 16f, 0.5f, medium),
    )
}

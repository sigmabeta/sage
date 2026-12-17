package net.sigmabeta.sage.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance

/**
 * The four non-text colours SAGE components use to tint status icons, separate from the Material
 * colour scheme so text never takes them.
 *
 * [SageTheme] provides a set computed from the active scheme by [defaultSageStatusColors] when the
 * app does not supply one; an app with its own status palette supplies all four through
 * `SageTheme(statusColors = ...)` or [ProvideSageStatusColors].
 */
@Immutable
data class SageStatusColors(
    /** Succeeded, Free and other positive states. */
    val positive: Color,

    /** Blocked, Over Budget, Claimed and other states needing attention. */
    val caution: Color,

    /** Failed, Stopped, In Use and other negative states. */
    val negative: Color,

    /** Asleep, Unreachable and other quiet inactive states. */
    val muted: Color,
)

/** The active [SageStatusColors]; `null` outside a [SageTheme] so [sageStatusColors] can supply defaults. */
val LocalSageStatusColors = staticCompositionLocalOf<SageStatusColors?> { null }

/**
 * The default status palette for [colorScheme]: [SageStatusColors.negative] is the scheme's
 * `error`, [SageStatusColors.muted] is its `outline`, and [SageStatusColors.positive] and
 * [SageStatusColors.caution] are accessible green and amber values for a light or dark surface.
 */
@Suppress("MagicNumber")
fun defaultSageStatusColors(colorScheme: ColorScheme): SageStatusColors {
    val dark = colorScheme.surface.luminance() < 0.5f
    return SageStatusColors(
        positive = if (dark) Color(0xFF73DC84) else Color(0xFF01732C),
        caution = if (dark) Color(0xFFFFB14D) else Color(0xFFA86900),
        negative = colorScheme.error,
        muted = colorScheme.outline,
    )
}

/** Provides [statusColors] to everything in [content]; [SageTheme] already does this. */
@Composable
fun ProvideSageStatusColors(
    statusColors: SageStatusColors,
    content: @Composable () -> Unit,
) {
    CompositionLocalProvider(LocalSageStatusColors provides statusColors, content = content)
}

/**
 * The active status palette: the one provided by [SageTheme] or [ProvideSageStatusColors], or the
 * defaults for [MaterialTheme]'s colour scheme when rendered outside a SAGE theme.
 */
@Composable
@ReadOnlyComposable
fun sageStatusColors(): SageStatusColors =
    LocalSageStatusColors.current ?: defaultSageStatusColors(MaterialTheme.colorScheme)

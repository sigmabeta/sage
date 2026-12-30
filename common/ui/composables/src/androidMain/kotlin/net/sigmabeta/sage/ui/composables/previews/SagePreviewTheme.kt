package net.sigmabeta.sage.ui.composables.previews

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import net.sigmabeta.sage.ui.MapStringProvider
import net.sigmabeta.sage.ui.SageComponentStringId
import net.sigmabeta.sage.ui.SageComponentStrings
import net.sigmabeta.sage.ui.StringProvider
import net.sigmabeta.sage.ui.composables.ProvideSageRenderers

/**
 * Preview wrapper for the shared renderer suite.
 *
 * A Material 3 theme in light or dark — following the system when [forceDark] is `false` — plus the
 * [net.sigmabeta.sage.ui.composables.LocalSageStringProvider] the renderers read accessibility
 * labels from. The provider is preview-only: English for the eight [SageComponentStringId]s, and
 * `id.toString()` for anything else, so a preview renders without an app's real string table.
 */
@Composable
internal fun SagePreview(
    forceDark: Boolean = false,
    typography: Typography = Typography(),
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = if (forceDark || isSystemInDarkTheme()) darkColorScheme() else lightColorScheme(),
        typography = typography,
    ) {
        ProvideSageRenderers(stringProvider = PreviewStringProvider) {
            content()
        }
    }
}

/** The renderers' 8 labels, plus `id.toString()` for anything an app's own rows might ask for. */
private val PreviewStringProvider: StringProvider =
    MapStringProvider(SageComponentStrings.english) { id -> id.toString() }

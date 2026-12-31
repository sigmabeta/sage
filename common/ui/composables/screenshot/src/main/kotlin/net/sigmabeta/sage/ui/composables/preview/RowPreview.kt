package net.sigmabeta.sage.ui.composables.preview

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import net.sigmabeta.sage.components.ListModel
import net.sigmabeta.sage.images.SourceInfo
import net.sigmabeta.sage.testing.screenshot.NoPreviewWrapper
import net.sigmabeta.sage.testing.screenshot.PreviewWrapper
import net.sigmabeta.sage.testing.screenshot.ScreenPreview
import net.sigmabeta.sage.ui.Icon
import net.sigmabeta.sage.ui.MapStringProvider
import net.sigmabeta.sage.ui.SageComponentStrings
import net.sigmabeta.sage.ui.composables.Content
import net.sigmabeta.sage.ui.composables.ProvideSageRenderers
import net.sigmabeta.sage.ui.composables.SageRenderers
import net.sigmabeta.sage.ui.composables.subs.ErrorImage

/** The picture of a document's first page. */
internal val pageImage = SourceInfo("page")

/** A picture that was made, but fails to load. */
internal val failedImage = SourceInfo("failed")

private val strings = MapStringProvider(SageComponentStrings.english)

/** Nothing loads in a preview, so the two pictures above are drawn here. */
private val renderers = SageRenderers(
    previewImage = { source, modifier ->
        if (source == failedImage) {
            ErrorImage(Icon.Library, contentDescription = null, modifier)
        } else {
            PagePicture(modifier)
        }
    },
)

/** [rows] one under the other, with a list's side margins. [wrapper] goes around them, inside the theme. */
@Composable
internal fun RowPreview(
    rows: List<ListModel>,
    darkTheme: Boolean,
    wrapper: PreviewWrapper = NoPreviewWrapper,
) = ScreenPreview(
    stringProvider = strings,
    theme = { content -> RowTheme(darkTheme, content) },
    wrapper = wrapper,
) {
    Column {
        rows.forEach { row ->
            row.Content(sink = { }, debug = false, mod = Modifier, pad = PaddingValues(horizontal = 16.dp))
        }
    }
}

@Composable
private fun RowTheme(darkTheme: Boolean, content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (darkTheme) darkColorScheme() else lightColorScheme()) {
        ProvideSageRenderers(stringProvider = strings, renderers = renderers, content = content)
    }
}

/** White paper with a centred title over lines of text. */
@Composable
@Suppress("MagicNumber")
private fun PagePicture(modifier: Modifier) = Canvas(modifier) {
    fun line(left: Float, top: Float, width: Float, height: Float) = drawRect(
        color = Color.DarkGray,
        topLeft = Offset(size.width * left, size.height * top),
        size = Size(size.width * width, size.height * height),
    )
    drawRect(Color.White)
    line(left = 0.3f, top = 0.08f, width = 0.4f, height = 0.04f)
    repeat(8) { index -> line(left = 0.12f, top = 0.22f + index * 0.09f, width = 0.76f, height = 0.02f) }
}

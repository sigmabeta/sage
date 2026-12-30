package net.sigmabeta.sage.ui.composables

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.components.RowGlyph
import net.sigmabeta.sage.components.StatusCardListModel
import net.sigmabeta.sage.components.StatusTone
import net.sigmabeta.sage.components.ValueIcon
import net.sigmabeta.sage.ui.Icon
import net.sigmabeta.sage.ui.composables.previews.PreviewActionSink
import net.sigmabeta.sage.ui.composables.previews.SagePreview
import net.sigmabeta.sage.ui.typography.sageTypography

private val StatusCardPreviewTypography = sageTypography(FontFamily.Default, FontFamily.Default)

@Preview
@Composable
private fun Light() {
    SagePreview(typography = StatusCardPreviewTypography) {
        Sample()
    }
}

@Preview(uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun Dark() {
    SagePreview(typography = StatusCardPreviewTypography) {
        Sample()
    }
}

private data object PreviewStatusCardAction : SageAction()

@Composable
@Suppress("MagicNumber", "LongMethod")
private fun Sample() {
    val padding = PaddingValues()
    val sink = PreviewActionSink {}
    Column(modifier = Modifier.background(MaterialTheme.colorScheme.background)) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier
                .horizontalScroll(rememberScrollState())
                .wrapContentSize()
                .padding(vertical = 8.dp),
        ) {
            StatusCard(
                StatusCardListModel(
                    dataId = 1L,
                    name = "Reading lamp",
                    leading = RowGlyph.Registry(Icon.Computer),
                    caption = "3 ready",
                    statusIcon = ValueIcon(Icon.CheckCircleOutline, StatusTone.POSITIVE, "Ready"),
                    clickAction = PreviewStatusCardAction,
                ),
                sink,
                Modifier,
                padding,
            )
            StatusCard(
                StatusCardListModel(
                    dataId = 2L,
                    name = "DEMO-57: Rebuild the search index",
                    leading = RowGlyph.Initial("D"),
                    caption = "studio-printer/tray-2",
                    statusIcon = ValueIcon(Icon.Play, StatusTone.NEUTRAL, "Working"),
                    clickAction = SageAction.Noop,
                ),
                sink,
                Modifier,
                padding,
            )
            StatusCard(
                StatusCardListModel(
                    dataId = 3L,
                    name = "Desk lamp",
                    leading = RowGlyph.Registry(Icon.Computer),
                ),
                sink,
                Modifier,
                padding,
            )
            StatusCard(
                StatusCardListModel(
                    dataId = 4L,
                    name = "Night light",
                    leading = RowGlyph.Registry(Icon.Calendar),
                    caption = "Next in 50 minutes",
                ),
                sink,
                Modifier,
                padding,
            )
        }
    }
}

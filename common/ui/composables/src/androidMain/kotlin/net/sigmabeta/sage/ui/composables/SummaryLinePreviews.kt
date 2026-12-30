package net.sigmabeta.sage.ui.composables

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.components.SummaryLineListModel
import net.sigmabeta.sage.ui.composables.previews.PreviewActionSink
import net.sigmabeta.sage.ui.composables.previews.SagePreview
import net.sigmabeta.sage.ui.typography.sageTypography

private val SummaryLinePreviewTypography = sageTypography(FontFamily.Default, FontFamily.Default)

@Preview
@Composable
private fun Light() {
    SagePreview(typography = SummaryLinePreviewTypography) {
        Sample()
    }
}

@Preview(uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun Dark() {
    SagePreview(typography = SummaryLinePreviewTypography) {
        Sample()
    }
}

private data object PreviewSummaryLineAction : SageAction()

@Composable
@Suppress("MagicNumber")
private fun Sample() {
    val padding = PaddingValues(horizontal = 16.dp)
    val sink = PreviewActionSink {}
    Column(modifier = Modifier.background(MaterialTheme.colorScheme.background)) {
        SummaryLine(
            SummaryLineListModel(
                dataId = 1L,
                text = "3 ready, 1 paused",
                clickAction = PreviewSummaryLineAction,
                clickLabel = "Open printers",
            ),
            sink,
            Modifier,
            padding,
        )
        SummaryLine(
            SummaryLineListModel(
                dataId = 2L,
                text = "2 open",
            ),
            sink,
            Modifier,
            padding,
        )
        SummaryLine(
            SummaryLineListModel(
                dataId = 3L,
                text = "No items waiting",
                clickAction = PreviewSummaryLineAction,
                clickLabel = "Open details",
            ),
            sink,
            Modifier,
            padding,
        )
    }
}

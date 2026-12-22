package net.sigmabeta.sage.ui.composables

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.components.NameCaptionValueActionListModel
import net.sigmabeta.sage.ui.composables.previews.PreviewActionSink
import net.sigmabeta.sage.ui.composables.previews.SagePreview

@Preview
@Composable
private fun Light() {
    SagePreview {
        PreviewRow()
    }
}

@Preview(uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun Dark() {
    SagePreview {
        PreviewRow()
    }
}

@Preview(widthDp = 360)
@Composable
private fun Narrow() {
    SagePreview {
        PreviewRow(width = 360.dp)
    }
}

@Composable
@Suppress("MagicNumber")
private fun PreviewRow(width: Dp? = null) {
    val rowModifier = if (width == null) Modifier else Modifier.width(width)
    Box(
        modifier = rowModifier.background(MaterialTheme.colorScheme.background),
    ) {
        val padding = PaddingValues(horizontal = 8.dp)
        val sink = PreviewActionSink { }
        Column {
            NameCaptionValueActionListItem(
                NameCaptionValueActionListModel(
                    dataId = 1234L,
                    name = "The Super Shinobi",
                    caption = "Yuzo Koshiro",
                    value = "2:18",
                    buttonLabel = "Download",
                    buttonAction = SageAction.Noop,
                ),
                sink,
                Modifier,
                padding,
            )
            NameCaptionValueActionListItem(
                NameCaptionValueActionListModel(
                    dataId = 1235L,
                    name = "Xenoblade Chronicles 3",
                    caption = "Yasunori Mitsuda, Mariam Abounnasr, Manami Kiyota, ACE+, Kenji Hiramatsu",
                    value = "4:05",
                    buttonLabel = "Download",
                    buttonAction = SageAction.Noop,
                    buttonEnabled = false,
                    error = "The download could not be started.",
                ),
                sink,
                Modifier,
                padding,
            )
        }
    }
}

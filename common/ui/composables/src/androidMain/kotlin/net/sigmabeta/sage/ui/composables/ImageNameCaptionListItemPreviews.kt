package net.sigmabeta.sage.ui.composables

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import net.sigmabeta.sage.ui.composables.previews.SagePreview
import net.sigmabeta.sage.ui.composables.previews.PreviewActionSink
import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.components.ImageNameCaptionListModel
import net.sigmabeta.sage.components.RowImageShape
import net.sigmabeta.sage.images.SourceInfo
import net.sigmabeta.sage.ui.Icon

@Preview
@Composable
private fun Light() {
    SagePreview {
        Box(
            modifier = Modifier.background(
                color = MaterialTheme.colorScheme.background
            )
        ) {
            Sample()
        }
    }
}

@Preview(uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun Dark() {
    SagePreview {
        Box(
            modifier = Modifier.background(
                color = MaterialTheme.colorScheme.background
            )
        ) {
            Sample()
        }
    }
}

@Preview(widthDp = 384)
@Preview(widthDp = 384, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Preview(widthDp = 720)
@Preview(widthDp = 720, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun Pages() {
    SagePreview {
        Column(
            modifier = Modifier.background(
                color = MaterialTheme.colorScheme.background
            )
        ) {
            listOf(false, true).forEach { active -> PageSample(active) }
        }
    }
}

@Composable
private fun PageSample(active: Boolean) {
    ImageNameCaptionListItem(
        ImageNameCaptionListModel(
            dataId = 1L,
            name = if (active) "Active page" else "Page",
            caption = "42 pages",
            sourceInfo = SourceInfo("page"),
            imagePlaceholder = Icon.Library,
            clickAction = SageAction.Noop,
            active = active,
            imageShape = RowImageShape.PAGE,
        ),
        PreviewActionSink {},
        Modifier,
        PaddingValues(horizontal = 16.dp)
    )
}

@Composable
@Suppress("MagicNumber")
private fun Sample() {
    var active by remember { mutableStateOf(false) }

    Column {
        ImageNameCaptionListItem(
            ImageNameCaptionListModel(
                dataId = 1234L,
                name = "Xenoblade Chronicles 3",
                caption = "Yasunori Mitsuda, Mariam Abounnasr, Manami Kiyota, ACE+, Kenji Hiramatsu",
                sourceInfo = SourceInfo("https://randomfox.ca/images/12.jpg"),
                imagePlaceholder = Icon.Person,
                actionableId = null,
                clickAction = SageAction.Noop,
                active = active,
            ),
            PreviewActionSink {},
            Modifier,
            PaddingValues(horizontal = 8.dp)
        )
        Button(
            onClick = { active = !active },
            modifier = Modifier.padding(8.dp),
        ) {
            Text(text = if (active) "Deactivate" else "Activate")
        }
    }
}

package net.sigmabeta.sage.ui.composables

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import kotlinx.collections.immutable.persistentListOf
import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.components.ImageCardLabel
import net.sigmabeta.sage.components.ImageCardListModel
import net.sigmabeta.sage.components.ImageCrop
import net.sigmabeta.sage.components.LabelTone
import net.sigmabeta.sage.images.SourceInfo
import net.sigmabeta.sage.ui.Icon
import net.sigmabeta.sage.ui.composables.previews.PreviewActionSink
import net.sigmabeta.sage.ui.composables.previews.SagePreview

@Preview
@Composable
private fun Light() {
    SagePreview {
        Sample()
    }
}

@Preview(uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun Dark() {
    SagePreview {
        Sample()
    }
}

@Composable
private fun Sample() {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .padding(8.dp),
    ) {
        ImageCard(
            ImageCardListModel(
                dataId = 1L,
                name = "Friday at the Blue Door",
                sourceInfo = SourceInfo("whatever"),
                imagePlaceholder = Icon.Album,
                aspectRatio = 0.45f,
                clickAction = SageAction.Noop,
                caption = "The same Song can appear twice.",
                labels = persistentListOf(
                    ImageCardLabel("Changed", LabelTone.HIGHLIGHT),
                    ImageCardLabel("Phone size", LabelTone.NOTICE),
                ),
            ),
            PreviewActionSink { },
            Modifier,
            PaddingValues(),
        )
        ImageCard(
            ImageCardListModel(
                dataId = 2L,
                name = "Component",
                sourceInfo = SourceInfo("whatever"),
                imagePlaceholder = Icon.Album,
                aspectRatio = 1f,
                clickAction = SageAction.Noop,
                caption = "On a panel, at most Real size.",
                pictureWidthDp = 64f,
                onPanel = true,
            ),
            PreviewActionSink { },
            Modifier,
            PaddingValues(),
        )
        ImageCard(
            ImageCardListModel(
                dataId = 3L,
                name = "A part of the picture",
                sourceInfo = SourceInfo("whatever"),
                imagePlaceholder = Icon.Album,
                aspectRatio = 1.6f,
                clickAction = SageAction.Noop,
                caption = "Shows the top left of the picture.",
                pictureCrop = ImageCrop(left = 0f, top = 0f, width = 0.5f, height = 0.5f),
            ),
            PreviewActionSink { },
            Modifier,
            PaddingValues(),
        )
    }
}

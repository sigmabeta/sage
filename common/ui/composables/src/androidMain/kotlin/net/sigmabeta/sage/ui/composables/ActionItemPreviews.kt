package net.sigmabeta.sage.ui.composables

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import net.sigmabeta.sage.ui.composables.previews.SagePreview
import net.sigmabeta.sage.ui.composables.previews.PreviewActionSink
import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.components.CtaListModel
import net.sigmabeta.sage.ui.Icon

@Preview
@Composable
private fun Selected() {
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

@Composable
private fun Sample() {
    Column {
        ActionItem(
            CtaListModel(
                Icon.FavoriteEmpty,
                "Find a path to the future",
                SageAction.Noop,
            ),
            PreviewActionSink { },
            padding = PaddingValues(horizontal = 16.dp),
            modifier = Modifier
        )
        ActionItem(
            CtaListModel(
                Icon.FavoriteEmpty,
                "Find a path to the future",
                SageAction.Noop,
                value = "24.6 MB",
            ),
            PreviewActionSink { },
            padding = PaddingValues(horizontal = 16.dp),
            modifier = Modifier
        )
    }
}

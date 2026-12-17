package net.sigmabeta.sage.ui.composables

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import net.sigmabeta.sage.components.CodeBlockListModel
import net.sigmabeta.sage.ui.composables.previews.SagePreview

@Preview
@Composable
private fun Light() {
    SagePreview {
        PreviewColumn()
    }
}

@Preview(uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun Dark() {
    SagePreview {
        PreviewColumn()
    }
}

@Composable
private fun PreviewColumn() {
    val padding = PaddingValues(horizontal = 16.dp)
    Column(modifier = Modifier.background(MaterialTheme.colorScheme.background)) {
        CodeBlockListItem(
            CodeBlockListModel(text = "sudo dnf install git", dataId = 1L),
            Modifier,
            padding,
        )
        CodeBlockListItem(
            CodeBlockListModel(
                text = "Start the build worker, or release the Claim on worker-2 with " +
                    "\"runner release worker-2\".",
                dataId = 2L,
                label = "Action for you to take:",
            ),
            Modifier,
            padding,
        )
        CodeBlockListItem(
            CodeBlockListModel(
                text = "git -C sage fetch origin main\ngit -C sage checkout origin/main",
                dataId = 3L,
            ),
            Modifier,
            padding,
        )
    }
}

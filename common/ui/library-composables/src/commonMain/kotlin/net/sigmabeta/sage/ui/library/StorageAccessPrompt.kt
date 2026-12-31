package net.sigmabeta.sage.ui.library

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import net.sigmabeta.sage.ui.SageLibraryStringId
import net.sigmabeta.sage.ui.SageStringId
import net.sigmabeta.sage.ui.composables.CrossfadeText
import net.sigmabeta.sage.ui.composables.text

/** The screen [StorageAccessGate] asks for file access with. Public for an app's screenshots; it only draws. */
@Composable
fun StorageAccessPrompt(
    rationale: SageStringId,
    onGrantClicked: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        CrossfadeText(
            text = SageLibraryStringId.FOLDER_PICKER_PERMISSION_TITLE.text(),
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center,
        )
        CrossfadeText(
            text = rationale.text(),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center,
            textModifier = Modifier.padding(top = 12.dp, bottom = 24.dp),
        )
        Button(onClick = onGrantClicked) {
            CrossfadeText(text = SageLibraryStringId.FOLDER_PICKER_PERMISSION_CTA.text())
        }
    }
}

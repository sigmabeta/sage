package net.sigmabeta.sage.ui.composables

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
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
    Column(modifier = Modifier.background(MaterialTheme.colorScheme.background)) {
        LogView(
            text = """
                $ ./gradlew :app:assembleDebug
                > Task :app:compileDebugKotlin
                > Task :app:assembleDebug
                BUILD SUCCESSFUL in 12s
            """.trimIndent(),
            modifier = Modifier
                .fillMaxWidth()
                .height(160.dp),
            contentDescription = "Build log",
        )
        LogView(
            text = "",
            modifier = Modifier
                .fillMaxWidth()
                .height(120.dp),
            contentDescription = "Build log",
        )
    }
}

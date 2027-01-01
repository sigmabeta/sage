package net.sigmabeta.sage.ui.library.preview

import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import net.sigmabeta.sage.components.RowImageShape
import net.sigmabeta.sage.library.scan.LibraryScanChangeKind
import net.sigmabeta.sage.testing.screenshot.DevicePreviews
import net.sigmabeta.sage.testing.screenshot.ScreenPreview
import net.sigmabeta.sage.ui.composables.Content

/** An entry of each shape that is newest, added, updated and removed, as it stands on a card. */
@DevicePreviews
@Composable
internal fun ScanEntries(darkTheme: Boolean = isSystemInDarkTheme()) = ScreenPreview(
    stringProvider = bookStrings,
    theme = { content -> BookTheme(darkTheme, content) },
) {
    Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer).padding(16.dp)) {
        RowImageShape.entries.forEach { shape ->
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
                modifier = Modifier.padding(vertical = 8.dp),
            ) { Entries(shape) }
        }
    }
}

@Composable
private fun Entries(shape: RowImageShape) {
    val atlases = atlases(shape, withPictures = shape == RowImageShape.CIRCLE)
    val ofEachKind = LibraryScanChangeKind.entries.map { kind -> atlases.first { it.kind == kind && !it.newest } }
    (listOf(atlases.first()) + ofEachKind).forEach { entry ->
        entry.Content(sink = { }, debug = false, mod = Modifier, pad = PaddingValues())
    }
}

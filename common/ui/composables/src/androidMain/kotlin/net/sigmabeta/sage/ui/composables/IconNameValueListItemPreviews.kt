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
import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.components.IconNameValueListModel
import net.sigmabeta.sage.components.RowGlyph
import net.sigmabeta.sage.components.StatusTone
import net.sigmabeta.sage.components.ValueIcon
import net.sigmabeta.sage.ui.Icon
import net.sigmabeta.sage.ui.composables.previews.PreviewActionSink
import net.sigmabeta.sage.ui.composables.previews.SagePreview

@Preview
@Composable
private fun Light() {
    SagePreview {
        Box(
            modifier = Modifier.background(
                color = MaterialTheme.colorScheme.background,
            ),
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
                color = MaterialTheme.colorScheme.background,
            ),
        ) {
            Sample()
        }
    }
}

@Composable
@Suppress("MagicNumber", "LongMethod")
private fun Sample() {
    var active by remember { mutableStateOf(false) }
    val padding = PaddingValues(horizontal = 16.dp)
    val sink = PreviewActionSink { }

    Column {
        IconNameValueListItem(
            IconNameValueListModel(
                dataId = 1L,
                name = "Build server",
                leading = RowGlyph.Registry(Icon.Computer),
                clickAction = SageAction.Noop,
                active = active,
            ),
            sink,
            Modifier,
            padding,
        )
        IconNameValueListItem(
            IconNameValueListModel(
                dataId = 2L,
                name = "Verify Console screenshots",
                leading = RowGlyph.Registry(Icon.Tag),
                valueIcon = ValueIcon(
                    icon = Icon.Warning,
                    tone = StatusTone.CAUTION,
                    contentDescription = "Needs attention",
                ),
            ),
            sink,
            Modifier,
            padding,
        )
        IconNameValueListItem(
            IconNameValueListModel(
                dataId = 3L,
                name = "Assemble the debug build",
                leading = RowGlyph.Initial("a"),
                valueIcon = ValueIcon(
                    icon = Icon.Person,
                    tone = StatusTone.NEGATIVE,
                    contentDescription = "Active",
                ),
            ),
            sink,
            Modifier,
            padding,
        )
        IconNameValueListItem(
            IconNameValueListModel(
                dataId = 4L,
                name = "Phone",
                leading = RowGlyph.App("phone"),
                value = "Android 16",
                valueIcon = ValueIcon(
                    icon = Icon.Tag,
                    tone = StatusTone.POSITIVE,
                    contentDescription = "Available",
                ),
            ),
            sink,
            Modifier,
            padding,
        )
        IconNameValueListItem(
            IconNameValueListModel(
                dataId = 5L,
                name = "practical",
                leading = RowGlyph.Registry(Icon.Computer),
                caption = "Thu 17 Dec 2026",
                value = "Up to date",
                valueIcon = ValueIcon(
                    icon = Icon.CheckCircleOutline,
                    tone = StatusTone.POSITIVE,
                    contentDescription = "Up to date",
                ),
                active = active,
            ),
            sink,
            Modifier,
            padding,
        )
        Button(
            onClick = { active = !active },
            modifier = Modifier.padding(8.dp),
        ) {
            Text(text = if (active) "Deactivate" else "Activate")
        }
    }
}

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
                name = "nas-intosh",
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
                name = "BASD-142: Verify Console screenshots",
                leading = RowGlyph.Registry(Icon.Tag),
                valueIcon = ValueIcon(
                    icon = Icon.Warning,
                    tone = StatusTone.CAUTION,
                    contentDescription = "Blocked",
                ),
            ),
            sink,
            Modifier,
            padding,
        )
        IconNameValueListItem(
            IconNameValueListModel(
                dataId = 3L,
                name = "VGLS-57: Assemble the debug build",
                leading = RowGlyph.Initial("v"),
                valueIcon = ValueIcon(
                    icon = Icon.Person,
                    tone = StatusTone.NEGATIVE,
                    contentDescription = "In Use",
                ),
            ),
            sink,
            Modifier,
            padding,
        )
        IconNameValueListItem(
            IconNameValueListModel(
                dataId = 4L,
                name = "pixel6a",
                leading = RowGlyph.App("pixel6a"),
                value = "Android 16",
                valueIcon = ValueIcon(
                    icon = Icon.Tag,
                    tone = StatusTone.POSITIVE,
                    contentDescription = "Free",
                ),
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

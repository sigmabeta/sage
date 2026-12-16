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
import net.sigmabeta.sage.appcomm.ActionSink
import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.components.ButtonEmphasis
import net.sigmabeta.sage.components.ButtonListModel
import net.sigmabeta.sage.components.FormMessageListModel
import net.sigmabeta.sage.components.FormMessageTone
import net.sigmabeta.sage.components.TextFieldListModel
import net.sigmabeta.sage.ui.composables.previews.PreviewActionSink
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
    val sink = PreviewActionSink {}
    Column(modifier = Modifier.background(MaterialTheme.colorScheme.background)) {
        Form(enabled = true, sink = sink)
        Form(enabled = false, sink = sink)
        FieldStatesForm(sink = sink)
    }
}

@Composable
private fun Form(enabled: Boolean, sink: ActionSink) {
    val padding = PaddingValues(horizontal = 16.dp)
    FormMessageListItem(FormMessageListModel("Sign in", FormMessageTone.HEADING, dataId = 1L), Modifier, padding)
    TextFieldListItem(
        TextFieldListModel(id = 2L, label = "Username", text = "", enabled = enabled),
        sink,
        Modifier,
        padding,
    )
    TextFieldListItem(
        TextFieldListModel(id = 3L, label = "Display name", text = "demo", enabled = enabled),
        sink,
        Modifier,
        padding,
    )
    TextFieldListItem(
        TextFieldListModel(id = 4L, label = "Password", text = "secret", masked = true, enabled = enabled),
        sink,
        Modifier,
        padding,
    )
    FormMessageListItem(
        FormMessageListModel("Incorrect username or password.", FormMessageTone.ERROR, dataId = 5L),
        Modifier,
        padding,
    )
    ButtonListItem(
        ButtonListModel("Continue", SageAction.Noop, enabled = enabled, dataId = 6L),
        sink,
        Modifier,
        padding,
    )
    ButtonListItem(
        ButtonListModel(
            label = "Use another account",
            clickAction = SageAction.Noop,
            enabled = enabled,
            dataId = 7L,
            emphasis = ButtonEmphasis.SECONDARY,
        ),
        sink,
        Modifier,
        padding,
    )
    FormMessageListItem(
        FormMessageListModel("Demo account: demo / demo", FormMessageTone.INFO, dataId = 8L),
        Modifier,
        padding,
    )
}

@Composable
private fun FieldStatesForm(sink: ActionSink) {
    val padding = PaddingValues(horizontal = 16.dp)
    FormMessageListItem(
        FormMessageListModel("Account details", FormMessageTone.HEADING, dataId = 101L),
        Modifier,
        padding,
    )
    TextFieldListItem(
        TextFieldListModel(
            id = 102L,
            label = "Server address",
            text = "https://example.org",
            supportingText = "The address of your library server.",
        ),
        sink,
        Modifier,
        padding,
    )
    TextFieldListItem(
        TextFieldListModel(
            id = 103L,
            label = "Description",
            text = "",
            supportingText = "A longer note that wraps onto another line when the form is narrow " +
                "and keeps wrapping as far as it needs to go.",
        ),
        sink,
        Modifier,
        padding,
    )
    ErrorFieldStates(sink, padding)
}

@Composable
private fun ErrorFieldStates(sink: ActionSink, padding: PaddingValues) {
    TextFieldListItem(
        TextFieldListModel(
            id = 104L,
            label = "Password",
            text = "secret",
            masked = true,
            supportingText = "Use at least 8 characters.",
            isError = true,
        ),
        sink,
        Modifier,
        padding,
    )
    TextFieldListItem(
        TextFieldListModel(
            id = 105L,
            label = "Display name",
            text = "demo",
            isError = true,
        ),
        sink,
        Modifier,
        padding,
    )
    TextFieldListItem(
        TextFieldListModel(
            id = 106L,
            label = "Username",
            text = "",
            supportingText = "Enter a username.",
            isError = true,
        ),
        sink,
        Modifier,
        padding,
    )
    TextFieldListItem(
        TextFieldListModel(
            id = 107L,
            label = "Email",
            text = "demo@example.org",
            enabled = false,
            supportingText = "This field is locked.",
            isError = true,
        ),
        sink,
        Modifier,
        padding,
    )
}

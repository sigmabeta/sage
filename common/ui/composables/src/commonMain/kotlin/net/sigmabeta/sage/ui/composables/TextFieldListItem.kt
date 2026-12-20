package net.sigmabeta.sage.ui.composables

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.VisualTransformation
import net.sigmabeta.sage.appcomm.ActionSink
import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.components.TextFieldListModel

/**
 * Renderer for a [TextFieldListModel]: a full-width outlined field with a floating label and
 * optional placeholder, supporting text and error state.
 *
 * The typed text is held here so typing echoes on the same frame; every change to the text is also
 * sent as [SageAction.TextFieldChanged]. The text is seeded from [TextFieldListModel.text] on
 * first render and again whenever [TextFieldListModel.resetKey] changes. The keyboard action is
 * Done ([SageAction.TextFieldDone]) or Next (move focus to the following field).
 *
 * A blank placeholder or supporting text passes no slot to the field at all, so a field at its
 * defaults has the same layout as a field without those parameters. Error supporting text is a
 * polite live region.
 */
@Composable
fun TextFieldListItem(
    model: TextFieldListModel,
    actionSink: ActionSink,
    modifier: Modifier,
    padding: PaddingValues,
) {
    // TextFieldValue (not a bare String) so a seeded value puts the cursor at its end.
    var fieldValue by remember(model.id, model.resetKey) {
        mutableStateOf(TextFieldValue(model.text, TextRange(model.text.length)))
    }
    val focusManager = LocalFocusManager.current
    val placeholderContent: (@Composable () -> Unit)? = if (model.placeholder.isNotBlank()) {
        { Text(text = model.placeholder) }
    } else {
        null
    }
    val supportingTextContent: (@Composable () -> Unit)? = if (model.supportingText.isNotBlank()) {
        {
            Text(
                text = model.supportingText,
                modifier = if (model.isError) {
                    Modifier.semantics { liveRegion = LiveRegionMode.Polite }
                } else {
                    Modifier
                },
            )
        }
    } else {
        null
    }

    OutlinedTextField(
        value = fieldValue,
        onValueChange = { value ->
            val changed = value.text != fieldValue.text
            fieldValue = value
            if (changed) actionSink.sendAction(SageAction.TextFieldChanged(model.id, value.text))
        },
        label = { Text(text = model.label) },
        placeholder = placeholderContent,
        supportingText = supportingTextContent,
        isError = model.isError,
        enabled = model.enabled,
        singleLine = true,
        visualTransformation = if (model.masked) PasswordVisualTransformation() else VisualTransformation.None,
        keyboardOptions = KeyboardOptions(
            keyboardType = if (model.masked) KeyboardType.Password else KeyboardType.Text,
            autoCorrectEnabled = false,
            imeAction = if (model.submitOnDone) ImeAction.Done else ImeAction.Next,
        ),
        keyboardActions = KeyboardActions(
            onDone = { actionSink.sendAction(SageAction.TextFieldDone(model.id)) },
            onNext = { focusManager.moveFocus(FocusDirection.Down) },
        ),
        modifier = modifier
            .listItemDebugOverlay("TextFieldListItem")
            .fillMaxWidth()
            .padding(padding)
            .padding(vertical = FORM_ROW_VERTICAL_PADDING),
    )
}

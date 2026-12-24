package net.sigmabeta.sage.ui.composables

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.editableText
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import net.sigmabeta.sage.appcomm.ActionSink
import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.components.TextFieldListModel
import net.sigmabeta.sage.ui.composables.utils.keepLeftAndRightKeys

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
    val state = remember(model.id, model.resetKey) { TextFieldState(model.text) }
    val reporter = remember(model.id) { TypedTextReporter() }
    SideEffect {
        reporter.follow(state)
        reporter.onTyped = { text -> actionSink.sendAction(SageAction.TextFieldChanged(model.id, text)) }
    }
    LaunchedEffect(state) {
        snapshotFlow { state.text.toString() }.collect { reporter.reportField() }
    }
    DisposableEffect(reporter) {
        // An undo in the frame the row leaves in: the collector above is cancelled before it hears of it.
        onDispose { reporter.reportField() }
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

    FormField(
        model = model,
        state = state,
        inputTransformation = reporter,
        placeholder = placeholderContent,
        supportingText = supportingTextContent,
        onKeyboardAction = {
            if (model.submitOnDone) {
                // An undo just before Done may not have been reported yet.
                reporter.reportField()
                actionSink.sendAction(SageAction.TextFieldDone(model.id))
            } else {
                focusManager.moveFocus(FocusDirection.Down)
            }
        },
        modifier = modifier
            .listItemDebugOverlay("TextFieldListItem")
            .fillMaxWidth()
            .padding(padding)
            .padding(vertical = FORM_ROW_VERTICAL_PADDING),
    )
}

/** The plain or the masked field of [model]'s row. The focus follows when the row changes from one to the other. */
@Composable
@Suppress("LongParameterList")
private fun FormField(
    model: TextFieldListModel,
    state: TextFieldState,
    inputTransformation: InputTransformation,
    placeholder: (@Composable () -> Unit)?,
    supportingText: (@Composable () -> Unit)?,
    onKeyboardAction: () -> Unit,
    modifier: Modifier,
) {
    val focusRequester = remember { FocusRequester() }
    val focused = remember { booleanArrayOf(false) }
    val focusedBeforeSwitch = remember(model.masked) { focused[0] }
    LaunchedEffect(model.masked) {
        if (focusedBeforeSwitch) focusRequester.requestFocus()
    }
    val fieldModifier = modifier
        .focusRequester(focusRequester)
        .onFocusChanged { focused[0] = it.isFocused }
        .keepLeftAndRightKeys()
    val keyboardOptions = KeyboardOptions(
        keyboardType = if (model.masked) KeyboardType.Password else KeyboardType.Text,
        autoCorrectEnabled = false,
        imeAction = if (model.submitOnDone) ImeAction.Done else ImeAction.Next,
    )

    if (model.masked) {
        OutlinedSecureTextField(
            state = state,
            // The field itself gives accessibility services the plain text, along with a note that it is hidden.
            modifier = fieldModifier.semantics { editableText = AnnotatedString(MASK.repeat(state.text.length)) },
            enabled = model.enabled,
            label = { Text(text = model.label) },
            placeholder = placeholder,
            supportingText = supportingText,
            isError = model.isError,
            inputTransformation = inputTransformation,
            // The default shows the last typed character for a moment.
            textObfuscationMode = TextObfuscationMode.Hidden,
            keyboardOptions = keyboardOptions,
            onKeyboardAction = { onKeyboardAction() },
        )
    } else {
        OutlinedTextField(
            state = state,
            modifier = fieldModifier,
            enabled = model.enabled,
            label = { Text(text = model.label) },
            placeholder = placeholder,
            supportingText = supportingText,
            isError = model.isError,
            inputTransformation = inputTransformation,
            keyboardOptions = keyboardOptions,
            onKeyboardAction = { onKeyboardAction() },
            lineLimits = TextFieldLineLimits.SingleLine,
        )
    }
}

/** The character Material draws for each hidden one. */
private const val MASK = "•"

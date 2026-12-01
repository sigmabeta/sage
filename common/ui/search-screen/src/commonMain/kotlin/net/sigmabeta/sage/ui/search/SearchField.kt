package net.sigmabeta.sage.ui.search

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import net.sigmabeta.sage.ui.Icon as SageIcon
import net.sigmabeta.sage.ui.vector

private val FieldShape = RoundedCornerShape(32.dp)
private val SidePadding = 16.dp
private val MinClickableSize = 48.dp
private const val HINT_ALPHA = 0.5f

/**
 * The pill-shaped search box: a back button, the text with a hint while empty, and a clear button
 * while it is not.
 *
 * The caller owns the text and every string, so feature text flows through the app's own
 * string mapping. The field asks for focus when it first enters composition, except under
 * `@Preview` and Paparazzi (`LocalInspectionMode`), where raising an IME crashes layoutlib.
 */
@Composable
@Suppress("LongParameterList", "LongMethod")
fun SearchField(
    text: String,
    hint: String,
    clearContentDescription: String,
    backContentDescription: String,
    onValueChange: (String) -> Unit,
    onClear: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = SidePadding)
            .shadow(elevation = 4.dp, shape = FieldShape),
    ) {
        val contentColor = MaterialTheme.colorScheme.onPrimaryContainer
        val textStyle = MaterialTheme.typography.titleMedium.copy(color = contentColor)

        Row(
            modifier = Modifier.background(MaterialTheme.colorScheme.primaryContainer),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ActionIcon(SageIcon.Back.vector(), backContentDescription, onBack)

            Box(
                modifier = Modifier
                    .weight(1.0f)
                    .padding(vertical = 4.dp),
            ) {
                val focusRequester = remember { FocusRequester() }
                val skipFocus = LocalInspectionMode.current
                LaunchedEffect(Unit) {
                    if (!skipFocus) focusRequester.requestFocus()
                }

                // The String overload of BasicTextField starts with its cursor at 0, which is wrong when
                // returning to a screen with a query already entered. Own the selection instead, and
                // put the cursor at the end of any text that wasn't typed into this field.
                var lastFieldValue by remember { mutableStateOf(valueWithCursorAtEnd(text)) }
                val fieldValue = if (lastFieldValue.text == text) lastFieldValue else valueWithCursorAtEnd(text)
                SideEffect { lastFieldValue = fieldValue }

                BasicTextField(
                    value = fieldValue,
                    onValueChange = { newValue ->
                        // Also called for cursor and selection changes, which aren't new queries.
                        val textChanged = newValue.text != lastFieldValue.text
                        lastFieldValue = newValue
                        if (textChanged) onValueChange(newValue.text)
                    },
                    singleLine = true,
                    textStyle = textStyle,
                    cursorBrush = SolidColor(contentColor),
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(focusRequester),
                )

                this@Row.AnimatedVisibility(visible = text.isEmpty()) {
                    Text(
                        text = hint,
                        style = textStyle,
                        modifier = Modifier
                            .alpha(HINT_ALPHA)
                            .fillMaxWidth(),
                    )
                }
            }

            AnimatedVisibility(visible = text.isNotEmpty()) {
                ActionIcon(SageIcon.Clear.vector(), clearContentDescription, onClear)
            }
        }
    }
}

private fun valueWithCursorAtEnd(text: String) = TextFieldValue(text = text, selection = TextRange(text.length))

@Composable
private fun ActionIcon(icon: ImageVector, contentDescription: String, onClick: () -> Unit) {
    Icon(
        imageVector = icon,
        contentDescription = contentDescription,
        tint = MaterialTheme.colorScheme.onPrimaryContainer,
        modifier = Modifier
            .clickable(onClick = onClick)
            .defaultMinSize(minHeight = MinClickableSize, minWidth = MinClickableSize)
            .padding(12.dp),
    )
}

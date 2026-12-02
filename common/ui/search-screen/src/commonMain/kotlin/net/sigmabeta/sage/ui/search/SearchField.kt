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
import androidx.compose.runtime.Stable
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
import kotlinx.coroutines.delay
import net.sigmabeta.sage.ui.Icon as SageIcon
import net.sigmabeta.sage.ui.vector

private val FieldShape = RoundedCornerShape(32.dp)
private val SidePadding = 16.dp
private val MinClickableSize = 48.dp
private const val HINT_ALPHA = 0.5f

/** How long the host and the field must agree before values it skipped are no longer awaited. */
private const val ECHO_LIMIT_MILLIS = 1_000L

/**
 * The pill-shaped search box: a back button, the text with a hint while empty, and a clear button
 * while it is not.
 *
 * The caller owns the text and every string, so feature text flows through the app's own
 * string mapping. The field asks for focus when it first enters composition, except under
 * `@Preview` and Paparazzi (`LocalInspectionMode`), where raising an IME crashes layoutlib.
 *
 * [text] may lag behind the typing: what was typed, and the cursor, stay until [text] changes to
 * something that is not an earlier typed value coming back. Such a change (a clear, a query from
 * history) is adopted with the cursor at its end. So a host can't refuse a keystroke by leaving [text]
 * as it was; it can answer with a different text. The clear button empties the field at once, and
 * [onClear] is expected to do the same to [text].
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
        val state = remember { SearchFieldState(text) }
        state.onHostText(text)
        val shown = state.value.text
        LaunchedEffect(text, shown) {
            if (text == shown) {
                delay(ECHO_LIMIT_MILLIS)
                state.forgetEchoes()
            }
        }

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

                BasicTextField(
                    value = state.value,
                    onValueChange = { newValue -> if (state.onEdit(newValue)) onValueChange(newValue.text) },
                    singleLine = true,
                    textStyle = textStyle,
                    cursorBrush = SolidColor(contentColor),
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(focusRequester),
                )

                this@Row.AnimatedVisibility(visible = shown.isEmpty()) {
                    Text(
                        text = hint,
                        style = textStyle,
                        modifier = Modifier
                            .alpha(HINT_ALPHA)
                            .fillMaxWidth(),
                    )
                }
            }

            AnimatedVisibility(visible = shown.isNotEmpty()) {
                ActionIcon(SageIcon.Clear.vector(), clearContentDescription) {
                    state.onEdit(valueWithCursorAtEnd(""))
                    onClear()
                }
            }
        }
    }
}

/**
 * What the field shows. The String overload of BasicTextField starts with its cursor at 0, which is
 * wrong when returning to a screen with a query already entered, and follows the host's text even
 * when that is an older one; this owns the text and the selection instead.
 */
@Stable
private class SearchFieldState(text: String) {
    var value by mutableStateOf(valueWithCursorAtEnd(text))
        private set

    private var hostText by mutableStateOf(text)

    /** Typed values the host hasn't sent back yet, oldest first. */
    private var echoes by mutableStateOf(emptyList<String>())

    /** Takes a change made in the field. True if the text changed, false for a cursor move. */
    fun onEdit(newValue: TextFieldValue): Boolean {
        val textChanged = newValue.text != value.text
        value = newValue
        if (textChanged) echoes += newValue.text
        return textChanged
    }

    /** Takes the host's text: an echo of something typed, or a change made elsewhere. */
    fun onHostText(text: String) {
        if (text == hostText) return
        hostText = text
        val echo = echoes.indexOf(text)
        if (echo >= 0) {
            echoes = echoes.drop(echo + 1)
        } else {
            echoes = emptyList()
            if (text != value.text) value = valueWithCursorAtEnd(text)
        }
    }

    /** Forgets values the host skipped, so that one of them set from outside later isn't taken for an echo. */
    fun forgetEchoes() {
        echoes = emptyList()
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

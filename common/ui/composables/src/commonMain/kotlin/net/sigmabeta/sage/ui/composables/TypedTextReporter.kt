package net.sigmabeta.sage.ui.composables

import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldBuffer

/**
 * Reports each new text of a field once, through [onTyped]. As the field's input transformation it does so
 * within the edit, before anything that comes after it, such as the keyboard's Done. It changes nothing itself.
 *
 * Undo and redo skip input transformations, so whoever shows the field also has to pass its text to [report].
 */
internal class TypedTextReporter(initialText: String) : InputTransformation {
    var onTyped: (String) -> Unit = {}

    private var reported = initialText

    override fun TextFieldBuffer.transformInput() = report(asCharSequence().toString())

    fun report(text: String) {
        if (text == reported) return
        reported = text
        onTyped(text)
    }
}

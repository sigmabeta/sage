package net.sigmabeta.sage.ui.composables

import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldBuffer
import androidx.compose.foundation.text.input.TextFieldState

/**
 * Reports each new text of the field it [follow]s once, through [onTyped]. As the field's input transformation it does
 * so within the edit, before anything that comes after it, such as the keyboard's Done. It changes nothing itself.
 *
 * Undo and redo skip input transformations, so whoever shows the field also has to call [reportField] when its text
 * changes, and before anything that depends on the text, such as the field leaving.
 */
internal class TypedTextReporter : InputTransformation {
    var onTyped: (String) -> Unit = {}

    private var field: TextFieldState? = null
    private var reported = ""

    /** Takes [field]'s text as known. An unreported undo in the field before it is dropped: its text was replaced. */
    fun follow(field: TextFieldState) {
        if (field === this.field) return
        this.field = field
        reported = field.text.toString()
    }

    override fun TextFieldBuffer.transformInput() = report(asCharSequence().toString())

    fun reportField() {
        field?.let { report(it.text.toString()) }
    }

    private fun report(text: String) {
        if (text == reported) return
        reported = text
        onTyped(text)
    }
}

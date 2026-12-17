package net.sigmabeta.sage.ui.composables.subs

import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics

/**
 * Exposes a built-in row's `active` state to accessibility services as `selected` semantics, so
 * screen readers announce the active row in a list. Apply it to the row's clickable root.
 */
internal fun Modifier.rowSelected(selected: Boolean): Modifier = semantics {
    this.selected = selected
}

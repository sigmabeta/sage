package net.sigmabeta.sage.tui

import com.github.ajalt.mordant.input.interactiveSelectList
import com.github.ajalt.mordant.terminal.Terminal
import net.sigmabeta.sage.ui.StringProvider

/**
 * Label and result mapping for [pick], split out so the mapping can be tested without a terminal.
 *
 * Rows get a one-based ordinal prefix, so duplicate labels still map back to their item, and the
 * trailing cancel row is the caller's cancel text from [StringProvider].
 */
object TuiPicker {
    /** The row labels [pick] shows: numbered item labels followed by [cancelLabel]. */
    fun <T> labels(items: List<T>, label: (T) -> String, cancelLabel: String): List<String> =
        items.mapIndexed { index, item -> "${index + 1}. ${label(item)}" } + cancelLabel

    /** Maps a selected row back to its item, or null when the choice is null, cancel or unknown. */
    fun <T> resolve(items: List<T>, choice: String?, cancelLabel: String): T? {
        if (choice == null || choice == cancelLabel) return null
        val ordinal = ordinalOf(choice)
        return ordinal?.let { items.getOrNull(it - 1) }
    }

    private fun ordinalOf(choice: String): Int? {
        val dot = choice.indexOf('.')
        return if (dot > 0) choice.substring(0, dot).toIntOrNull() else null
    }
}

/**
 * Arrow-key picker over [items] rendered by [label], with a trailing cancel row from [strings].
 * Ordinal prefixes keep every row unique, so the selected string maps back to its item. Returns
 * null on cancel (or q / Esc).
 */
fun <T> Terminal.pick(
    strings: StringProvider,
    items: List<T>,
    title: String,
    label: (T) -> String,
): T? {
    val cancel = strings.getString(TuiStringId.CANCEL)
    val rows = TuiPicker.labels(items, label, cancel)
    val choice = interactiveSelectList(rows, title = title)
    return TuiPicker.resolve(items, choice, cancel)
}

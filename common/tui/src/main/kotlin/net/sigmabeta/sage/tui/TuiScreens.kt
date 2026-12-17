package net.sigmabeta.sage.tui

/**
 * Pure text screen builders. They take plain strings and return newline-terminated text, never a
 * terminal, so the same rendering serves the TUI, one-shot CLI output and tests.
 */
object TuiScreens {

    /** One menu row. A heading is not selectable and takes no cursor position. */
    sealed class Row {
        data class Heading(val label: String) : Row()

        data class Item(
            val label: String,
            val detail: String = "",
            val checked: Boolean? = null,
        ) : Row()
    }

    /**
     * Renders a menu: title, optional intro lines, rows, then a help line.
     *
     * [selected] counts selectable [Row.Item]s, not [Row.Heading]s; an out-of-range cursor (or -1)
     * draws no marker. A checked item is prefixed `[x] ` or `[ ] `, and a non-empty detail follows
     * the label after an em dash. A heading is separated from the preceding row by a blank line.
     */
    fun menu(title: String, intro: List<String>, rows: List<Row>, selected: Int, help: String): String {
        val b = StringBuilder()
        b.append(title).append('\n')
        if (intro.isNotEmpty()) {
            b.append('\n')
            for (line in intro) b.append(line).append('\n')
        }
        b.append('\n')
        var pick = 0
        var first = true
        for (row in rows) {
            when (row) {
                is Row.Heading -> {
                    if (!first) b.append('\n')
                    b.append(row.label).append('\n')
                    first = false
                }

                is Row.Item -> {
                    val marker = if (pick == selected) "> " else "  "
                    pick++
                    b.append(marker)
                    row.checked?.let { b.append(if (it) "[x] " else "[ ] ") }
                    b.append(row.label)
                    if (row.detail.isNotEmpty()) b.append(" — ").append(row.detail)
                    b.append('\n')
                    first = false
                }
            }
        }
        b.append('\n').append(help).append('\n')
        return b.toString()
    }

    /**
     * Lays out a header and [rows] in aligned columns, with two spaces between columns and no
     * trailing spaces on a line. Values are never truncated. Column widths are measured in UTF-8
     * bytes, so a multibyte cell keeps the byte-column alignment earlier renderers used.
     *
     * When [selected] is non-negative, the selected row's first cell is prefixed `> ` and every row's
     * first cell `  `, as a cursor column; pass -1 for no cursor column.
     */
    fun table(headers: List<String>, rows: List<List<String>>, selected: Int = -1): String {
        val marked = markRows(rows, selected)
        val widths = IntArray(headers.size) { index -> byteLen(headers[index]) }
        for (row in marked) {
            row.forEachIndexed { index, value ->
                if (index < widths.size && byteLen(value) > widths[index]) widths[index] = byteLen(value)
            }
        }
        val b = StringBuilder()
        b.append(renderLine(headers, widths)).append('\n')
        for (row in marked) b.append(renderLine(row, widths)).append('\n')
        return b.toString()
    }

    /** Renders one already formatted status line as printed, newline-terminated. */
    fun statusLine(text: String): String = text + "\n"

    private fun markRows(rows: List<List<String>>, selected: Int): List<List<String>> {
        if (selected < 0) return rows
        return rows.mapIndexed { index, row ->
            val marker = if (index == selected) "> " else "  "
            if (row.isEmpty()) listOf(marker) else listOf(marker + row[0]) + row.drop(1)
        }
    }

    private fun renderLine(cells: List<String>, widths: IntArray): String {
        val padded = cells.mapIndexed { index, cell ->
            if (index < widths.size) pad(cell, widths[index]) else cell
        }
        return padded.joinToString("  ").trimEnd(' ')
    }

    private fun pad(value: String, width: Int): String {
        val length = byteLen(value)
        return if (length >= width) value else value + " ".repeat(width - length)
    }

    private fun byteLen(value: String): Int = value.toByteArray(Charsets.UTF_8).size
}

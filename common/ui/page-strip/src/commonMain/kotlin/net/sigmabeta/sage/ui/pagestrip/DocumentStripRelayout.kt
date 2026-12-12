package net.sigmabeta.sage.ui.pagestrip

/**
 * Where the strip sits when its documents change under the same viewport and zoom: a document's
 * real shape replaces its hint, or documents are added or removed. [old] sat at [oldOffset] with
 * [oldFocused] focused; [newFocused] is the same Page found again (by its document's key) in [new].
 *
 * - The Focused page's centre stays at the same x on screen, so the documents before it may grow or
 *   shrink without the reader seeing it. If it was fully visible, the strip isn't zoomed and it still
 *   fits, the strip then shifts by the least amount that keeps it whole.
 * - When the Focused page didn't survive ([oldFocused] null: its document was removed, or its Page is
 *   past the document's real end), [newFocused] is placed as [placePage] says.
 * - The offset is then clamped with [panBounds].
 */
internal fun relayout(
    old: DocumentStripLayout,
    oldOffset: Float,
    oldFocused: PagePosition?,
    new: DocumentStripLayout,
    newFocused: PagePosition,
): DocumentStripPosition {
    if (oldFocused == null) return placePage(new, newFocused)
    val oldPage = old.globalIndex(oldFocused)
    val newPage = new.globalIndex(newFocused)
    val centreOnScreen = old.pageStart(oldPage) + old.pageWidth(oldPage) / 2f - oldOffset
    var offset = new.pageStart(newPage) + new.pageWidth(newPage) / 2f - centreOnScreen
    val keepWhole = !isZoomedIn(new.zoom) &&
        new.pageWidth(newPage) <= new.viewportWidth + DocumentStripLayout.EPSILON &&
        old.isFullyVisible(oldPage, oldOffset)
    if (keepWhole) {
        val start = new.pageStart(newPage)
        val end = start + new.pageWidth(newPage)
        offset = when {
            start < offset -> start
            end > offset + new.viewportWidth -> end - new.viewportWidth
            else -> offset
        }
    }
    return DocumentStripPosition(offset.coerceIn(panBounds(new, newFocused)), newFocused)
}

package net.sigmabeta.sage.ui.pagestrip

/**
 * What one press saw of the viewport resizing under it. While a pointer is down outside a paging
 * drag, telephoto owns the gesture and keeps its own offset through a resize, because moving it
 * would cancel the gesture. This keeps where the strip was before the first such resize, so that
 * once the press ends the strip can be put where [resize] says from there, unless the press panned
 * or zoomed.
 */
internal class PressedResize {
    private var before: BeforeResize? = null
    private var moved = false

    /** A press starts: nothing has resized or moved under it yet. */
    fun start() = clear()

    /** The viewport resized under the press with the strip at [offset] in [layout], [focused] focused. */
    fun resized(layout: DocumentStripLayout, offset: Float, focused: PagePosition) {
        if (before == null) before = BeforeResize(layout, offset, focused)
    }

    /** Telephoto panned or zoomed the strip during the press. */
    fun moved() {
        moved = true
    }

    /**
     * The press ends: returns where the strip was before the first resize under it, or null when
     * nothing resized or the press panned or zoomed. Forgets the press either way.
     */
    fun end(): BeforeResize? = before?.takeIf { !moved }.also { clear() }

    /** Forgets the press: the documents changed, or the strip emptied or left the screen. */
    fun clear() {
        before = null
        moved = false
    }
}

/** Where the strip was, at [offset] in [layout] with [focused] focused, before a resize under a press. */
internal class BeforeResize(
    private val layout: DocumentStripLayout,
    private val offset: Float,
    private val focused: PagePosition,
) {
    /**
     * Where [resize] puts the strip in [now] from here, or null when the zoom or the documents
     * differ: the strip was zoomed or re-laid out since, and this position means nothing there.
     */
    fun placeIn(now: DocumentStripLayout): DocumentStripPosition? {
        val fits = now.zoom == layout.zoom && now.documents == layout.documents && now.gap == layout.gap &&
            focused.document in now.documents.indices
        return if (fits) resize(layout, offset, now, focused) else null
    }
}

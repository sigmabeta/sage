package net.sigmabeta.sage.ui.desktopwindow

/** The two `Storage` keys a window's size is kept under. */
data class WindowSizeKeys(val width: String, val height: String) {
    companion object {
        /** The keys the existing desktop apps use. */
        val Default = WindowSizeKeys(width = "window.width", height = "window.height")
    }
}

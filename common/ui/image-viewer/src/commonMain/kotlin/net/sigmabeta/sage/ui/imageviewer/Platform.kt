package net.sigmabeta.sage.ui.imageviewer

/** Whether the viewer answers Escape itself, rather than leaving it to the app's own listener. */
internal expect val closesOnEscape: Boolean

/** What the wheel reports for one notch: pixels in a browser, and notches elsewhere. */
internal expect val wheelNotch: Float

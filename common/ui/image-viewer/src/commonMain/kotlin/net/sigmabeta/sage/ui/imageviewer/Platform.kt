package net.sigmabeta.sage.ui.imageviewer

/** Whether the viewer answers Escape itself, rather than leaving it to the app's own listener. */
internal expect val closesOnEscape: Boolean

/** Whether the reader asked for less motion in a way that Compose's animations don't already follow. */
internal expect fun prefersReducedMotion(): Boolean

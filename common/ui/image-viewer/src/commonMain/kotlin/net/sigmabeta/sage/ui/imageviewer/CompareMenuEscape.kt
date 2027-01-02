package net.sigmabeta.sage.ui.imageviewer

import androidx.compose.runtime.Composable

/**
 * While a picker's menu is open, closes it on Escape before anything else sees the key. A browser keeps this as a
 * capture listener on `window`, so the app's own Escape listener does not also go back; other platforms do nothing.
 */
@Composable
internal expect fun HoldMenuEscape(isOpen: Boolean, onEscape: () -> Unit)

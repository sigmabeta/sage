package net.sigmabeta.sage.ui.composables

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.runtime.Composable

/**
 * The insets of the system's bars and the display cutouts, the same whether the bars are shown or hidden.
 *
 * For what an app's own bars draw behind the system's. With the usual insets an app bar would change its size
 * while the system's bars come and go, and move whatever is laid out beside it.
 */
@Composable
expect fun steadyBarInsets(): WindowInsets

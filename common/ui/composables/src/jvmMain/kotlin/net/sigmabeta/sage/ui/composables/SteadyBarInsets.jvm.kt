package net.sigmabeta.sage.ui.composables

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.runtime.Composable

/** Nothing here hides the platform's bars by itself. */
@Composable
actual fun steadyBarInsets(): WindowInsets = WindowInsets.systemBars.union(WindowInsets.displayCutout)

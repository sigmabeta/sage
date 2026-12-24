package net.sigmabeta.sage.testing

import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.platform.registerSkikoComposeImplementation

@OptIn(InternalComposeUiApi::class)
actual fun setUpSkiko() = registerSkikoComposeImplementation()

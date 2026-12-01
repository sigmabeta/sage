package net.sigmabeta.sage.ui.typography

import androidx.compose.ui.text.PlatformTextStyle

// No legacy font-padding setting exists here, so slots carry no platform style.
actual fun expectedPlatformStyle(): PlatformTextStyle? = null

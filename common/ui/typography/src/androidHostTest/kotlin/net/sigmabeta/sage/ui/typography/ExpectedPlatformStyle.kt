package net.sigmabeta.sage.ui.typography

import androidx.compose.ui.text.PlatformTextStyle

// The apps this scale came from drop Android's legacy extra font padding.
actual fun expectedPlatformStyle(): PlatformTextStyle? = PlatformTextStyle(includeFontPadding = false)

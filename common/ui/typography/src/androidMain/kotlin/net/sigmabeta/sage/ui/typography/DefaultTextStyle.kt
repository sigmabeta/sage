package net.sigmabeta.sage.ui.typography

import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle

private val noFontPadding = PlatformTextStyle(includeFontPadding = false)

internal actual fun defaultTextStyle(): TextStyle = TextStyle.Default.copy(platformStyle = noFontPadding)

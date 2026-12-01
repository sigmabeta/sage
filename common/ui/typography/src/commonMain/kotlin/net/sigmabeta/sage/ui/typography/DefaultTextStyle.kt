package net.sigmabeta.sage.ui.typography

import androidx.compose.ui.text.TextStyle

/**
 * The style every slot of the shared scale starts from. Android drops the legacy extra font
 * padding around text; other platforms have no such setting and use [TextStyle.Default].
 */
internal expect fun defaultTextStyle(): TextStyle

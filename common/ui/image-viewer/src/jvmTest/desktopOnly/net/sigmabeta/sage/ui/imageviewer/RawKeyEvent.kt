package net.sigmabeta.sage.ui.imageviewer

import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType

/** The desktop's event can't say that it [isRepeat]. */
@OptIn(InternalComposeUiApi::class)
@Suppress("UNUSED_PARAMETER")
internal fun rawKeyEvent(key: Key, isDown: Boolean, isRepeat: Boolean): KeyEvent =
    KeyEvent(key, if (isDown) KeyEventType.KeyDown else KeyEventType.KeyUp)

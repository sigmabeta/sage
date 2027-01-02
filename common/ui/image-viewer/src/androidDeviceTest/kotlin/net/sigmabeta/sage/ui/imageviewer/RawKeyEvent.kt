package net.sigmabeta.sage.ui.imageviewer

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.nativeKeyCode
import android.view.KeyEvent as AndroidKeyEvent

internal fun rawKeyEvent(key: Key, isDown: Boolean, isRepeat: Boolean): KeyEvent = KeyEvent(
    AndroidKeyEvent(
        0L,
        0L,
        if (isDown) AndroidKeyEvent.ACTION_DOWN else AndroidKeyEvent.ACTION_UP,
        key.nativeKeyCode,
        if (isRepeat) 1 else 0,
    ),
)

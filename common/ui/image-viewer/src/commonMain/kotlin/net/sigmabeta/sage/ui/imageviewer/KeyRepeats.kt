package net.sigmabeta.sage.ui.imageviewer

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.type

/**
 * Tells a new press of a key from the repeats of one that is held, whoever had the focus when it went down.
 *
 * A menu and the view behind it take their keys apart, and neither is told of a release whose press went to the
 * other. So what may happen only once for a press looks at this, and never waits for a release.
 */
internal fun interface KeyRepeats {
    /** Whether [event], which is being delivered now, is a key going down again that has not been released. */
    fun isRepeat(event: KeyEvent): Boolean
}

/** Whether [event] starts a new press. */
internal fun KeyRepeats.isPress(event: KeyEvent): Boolean = event.type == KeyEventType.KeyDown && !isRepeat(event)

/** The platform's own [KeyRepeats], for as long as this is composed. */
@Composable
internal expect fun rememberKeyRepeats(): KeyRepeats

/** For tests, whose keys come from no platform. */
internal val LocalKeyRepeats = staticCompositionLocalOf<KeyRepeats?> { null }

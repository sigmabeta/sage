package net.sigmabeta.sage.ui.keyboardfocus

import androidx.compose.ui.input.key.Key

/** What a page-turning pedal asks for: [FORWARD] is its right pedal, [BACK] its left one. */
enum class PedalKey { FORWARD, BACK }

/**
 * The [PedalKey] that [key] stands for, or `null` for every other key. A pedal is a keyboard that sends
 * PageDown and PageUp, or Right and Left.
 */
fun pedalKey(key: Key): PedalKey? = when (key) {
    Key.PageDown, Key.DirectionRight -> PedalKey.FORWARD
    Key.PageUp, Key.DirectionLeft -> PedalKey.BACK
    else -> null
}

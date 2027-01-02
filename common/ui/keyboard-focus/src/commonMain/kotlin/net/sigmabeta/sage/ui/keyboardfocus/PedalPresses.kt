package net.sigmabeta.sage.ui.keyboardfocus

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/** Tells the presses of a key from the key-downs a keyboard repeats while it is held. */
internal class PedalPresses(private val timeSource: TimeSource = TimeSource.Monotonic) {
    /** The keys that are down, each with its latest key-down. */
    private val held = mutableMapOf<Key, TimeMark>()

    /**
     * Whether this key-down of [key] starts a press. [isRepeat] is what the platform says about it, `null` if
     * it says nothing. Then it is a repeat if [key] is down, unless its last key-down is so long ago that
     * the key-up must have gone elsewhere, such as to a menu that opened meanwhile.
     */
    fun down(key: Key, isRepeat: Boolean?): Boolean {
        val last = held[key]
        held[key] = timeSource.markNow()
        return !(isRepeat ?: (last != null && last.elapsedNow() < LONGEST_REPEAT_DELAY))
    }

    fun up(key: Key) {
        held -= key
    }

    /** No key is down any more as far as can be told: their key-ups may never come. */
    fun forget() = held.clear()

    private companion object {
        /** About the longest wait before the first repeat that a desktop can be set to. */
        val LONGEST_REPEAT_DELAY = 2.seconds
    }
}

/** Whether a held key sent this key-down again; `null` where Compose doesn't pass on what the platform knows. */
internal expect fun KeyEvent.isRepeat(): Boolean?

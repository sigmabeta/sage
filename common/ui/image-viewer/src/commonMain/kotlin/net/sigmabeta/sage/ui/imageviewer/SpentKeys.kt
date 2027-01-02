package net.sigmabeta.sage.ui.imageviewer

import androidx.compose.ui.input.key.Key

/** Remembers keys whose current press a menu has spent, until they are released. */
internal class SpentKeys {
    private val keys = mutableSetOf<Key>()

    fun isSpent(key: Key): Boolean = key in keys

    fun spend(key: Key) {
        keys.add(key)
    }

    /** Whether [key] belongs to a press already spent; a release forgets it. */
    fun swallow(key: Key, isDown: Boolean): Boolean {
        if (key !in keys) return false
        if (!isDown) keys.remove(key)
        return true
    }
}

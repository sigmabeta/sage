@file:OptIn(ExperimentalTestApi::class)

package net.sigmabeta.sage.ui.imageviewer

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.performKeyPress

/**
 * A keyboard as a real window hands it on: every event goes to whoever has the focus by then, an open menu or the
 * view, and a held key's repeats are marked. Whether a release counts is Compose's choice, which drops the ones whose
 * press that owner never saw.
 */
internal class CompareKeyboard(private val scene: CompareScene) {
    private var isRepeating = false

    val repeats = KeyRepeats { isRepeating }

    /** Presses [key], and leaves it down. */
    fun down(key: Key) = send(key, isDown = true)

    /** The repeats of [key] in a second of holding it. */
    fun repeat(key: Key) {
        repeat(REPEATS) {
            scene.ui.mainClock.advanceTimeBy(REPEAT_MILLIS)
            send(key, isDown = true, isRepeat = true)
        }
        scene.settle()
    }

    fun up(key: Key) = send(key, isDown = false)

    /** Presses and releases [key], before anything can follow the press if it [isQuick]. */
    fun press(key: Key, isQuick: Boolean = false) {
        down(key)
        if (!isQuick) scene.settle()
        up(key)
        scene.settle()
    }

    /** Holds [key] for a second. */
    fun hold(key: Key) {
        down(key)
        repeat(key)
        up(key)
        scene.settle()
    }

    private fun send(key: Key, isDown: Boolean, isRepeat: Boolean = false) {
        isRepeating = isRepeat
        val isMenuOpen = scene.ui.onAllNodesWithTag(MENU_TAG).fetchSemanticsNodes().isNotEmpty()
        val owner = if (isMenuOpen) scene.menu() else scene.stage
        owner.performKeyPress(rawKeyEvent(key, isDown, isRepeat))
        isRepeating = false
    }

    private companion object {
        const val REPEATS = 20
        const val REPEAT_MILLIS = 50L
    }
}

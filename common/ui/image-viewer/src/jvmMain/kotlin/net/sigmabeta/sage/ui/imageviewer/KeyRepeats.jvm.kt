package net.sigmabeta.sage.ui.imageviewer

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.input.key.KeyEvent
import java.awt.AWTEvent
import java.awt.KeyEventDispatcher
import java.awt.KeyboardFocusManager
import java.awt.Toolkit
import java.awt.event.AWTEventListener
import java.awt.event.WindowEvent
import java.awt.event.KeyEvent as AwtKeyEvent

@Composable
internal actual fun rememberKeyRepeats(): KeyRepeats {
    val repeats = remember { DesktopKeyRepeats() }
    DisposableEffect(repeats) {
        repeats.start()
        onDispose(repeats::stop)
    }
    return repeats
}

/**
 * The desktop marks no repeats, so this watches every key of the app's windows, before whatever has the focus.
 *
 * Another app gets the release once it has the focus. So nothing counts as held after that, and a key still held
 * on coming back counts as pressed anew.
 */
internal class DesktopKeyRepeats :
    KeyRepeats,
    KeyEventDispatcher,
    AWTEventListener {
    private val held = mutableSetOf<Pair<Int, Int>>()
    private var isRepeat = false

    fun start() {
        KeyboardFocusManager.getCurrentKeyboardFocusManager().addKeyEventDispatcher(this)
        Toolkit.getDefaultToolkit().addAWTEventListener(this, AWTEvent.WINDOW_FOCUS_EVENT_MASK)
    }

    fun stop() {
        KeyboardFocusManager.getCurrentKeyboardFocusManager().removeKeyEventDispatcher(this)
        Toolkit.getDefaultToolkit().removeAWTEventListener(this)
    }

    override fun isRepeat(event: KeyEvent): Boolean = isRepeat

    override fun dispatchKeyEvent(event: AwtKeyEvent): Boolean {
        val key = event.keyCode to event.keyLocation
        when (event.id) {
            AwtKeyEvent.KEY_PRESSED -> isRepeat = !held.add(key)
            AwtKeyEvent.KEY_RELEASED -> held.remove(key)
        }
        return false
    }

    override fun eventDispatched(event: AWTEvent) {
        // Between two windows of the app, the keys still come here.
        val isOtherApp = event.id == WindowEvent.WINDOW_LOST_FOCUS && (event as WindowEvent).oppositeWindow == null
        if (isOtherApp) forgetHeld()
    }

    fun forgetHeld() = held.clear()
}

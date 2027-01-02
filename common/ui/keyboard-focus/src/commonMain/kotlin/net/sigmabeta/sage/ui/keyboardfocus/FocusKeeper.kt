package net.sigmabeta.sage.ui.keyboardfocus

import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.FocusState
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusTarget
import androidx.compose.ui.focus.onFocusEvent
import kotlinx.coroutines.channels.Channel

/**
 * Keeps focus within the container that has [modifier]: while [keep] runs and nothing in it has focus,
 * the container itself takes it.
 */
internal class FocusKeeper {
    private val requester = FocusRequester()
    private val losses = Channel<Unit>(Channel.CONFLATED)
    private var hasFocus = false
    private var isHolding = false
    private var isClaiming = false

    /**
     * The container can take focus only by [keep], so it is no stop for Tab or the arrow keys. It is a plain focus
     * target, which has no indication and, unlike a button, can have focus in Android's touch mode.
     */
    val modifier: Modifier = Modifier
        .focusRequester(requester)
        .focusProperties { canFocus = isClaiming || isHolding }
        .onFocusEvent(::onFocusEvent)
        .focusTarget()

    private fun onFocusEvent(state: FocusState) {
        hasFocus = state.hasFocus
        isHolding = state.isFocused
        if (!hasFocus) losses.trySend(Unit)
    }

    /**
     * Takes focus now, unless something in the container has it, and each time it is lost. That waits for its turn
     * on the main thread: Tab, for one, clears focus on its way from the last element to the first.
     */
    suspend fun keep() {
        claim()
        for (loss in losses) claim()
    }

    private fun claim() {
        if (hasFocus) return
        isClaiming = true
        try {
            requester.requestFocus()
        } finally {
            isClaiming = false
        }
    }
}

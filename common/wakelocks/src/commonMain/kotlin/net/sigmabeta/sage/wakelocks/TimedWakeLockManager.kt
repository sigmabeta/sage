package net.sigmabeta.sage.wakelocks

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.sigmabeta.sage.appcomm.ActionSink
import net.sigmabeta.sage.appcomm.EventDispatcher
import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.appcomm.SageEvent
import net.sigmabeta.sage.coroutines.SageDispatchers
import net.sigmabeta.sage.ui.SageStringId
import net.sigmabeta.sage.ui.StringProvider
import kotlin.time.Duration.Companion.minutes

/** The platform's own way to keep the screen on. Only called on the main thread. */
fun interface ScreenOnSwitch {
    fun setScreenOn(on: Boolean)
}

/** The app's strings for the snackbar shown when the screen may sleep again: its text and its action. */
data class ScreenOffSnackbar(val message: SageStringId, val keepOnLabel: SageStringId)

/**
 * Keeps the screen on through [screen] for [DURATION_SCREEN_ON] after the latest [keepScreenOn], so a
 * document left open doesn't hold it on for ever. When the time is up it shows [snackbar], whose
 * action starts the time again for the owner that still holds the lock.
 *
 * One per app, on the app's [coroutineScope]. Its methods may be called from any thread; every
 * decision is made on the main dispatcher, in the order the calls arrived.
 */
class TimedWakeLockManager(
    private val screen: ScreenOnSwitch,
    private val eventDispatcher: EventDispatcher,
    private val coroutineScope: CoroutineScope,
    private val dispatchers: SageDispatchers,
    private val stringProvider: StringProvider,
    private val snackbar: ScreenOffSnackbar,
) : WakeLockManager,
    ActionSink {
    private var screenOnTimer: Job? = null

    /** The token of the screen holding the lock, kept for the snackbar action until it releases. */
    private var activeOwner: Any? = null
    private var isLocked = false

    override fun keepScreenOn(owner: Any) {
        coroutineScope.launch(dispatchers.main) { startTimer(owner) }
    }

    override fun allowScreenOff(owner: Any) {
        coroutineScope.launch(dispatchers.main) { release(owner) }
    }

    override fun sendAction(action: SageAction) {
        if (action == SageAction.KeepScreenOnSnackCtaClicked) {
            coroutineScope.launch(dispatchers.main) { activeOwner?.let(::startTimer) }
        }
    }

    private fun startTimer(owner: Any) {
        activeOwner = owner
        isLocked = true
        screenOnTimer?.cancel()
        eventDispatcher.sendEvent(SageEvent.ScreenOnTimerStarted)
        screen.setScreenOn(true)
        // The time is counted on computation. Cancelling the job on main also stops an expiry that is
        // already on its way back to main.
        screenOnTimer = coroutineScope.launch(dispatchers.computation) {
            delay(DURATION_SCREEN_ON)
            withContext(dispatchers.main) { expire() }
        }
    }

    private fun release(owner: Any) {
        if (activeOwner !== owner) return
        activeOwner = null
        if (!isLocked) return
        screenOnTimer?.cancel()
        unlock(reason = "Disabled")
    }

    private fun expire() {
        unlock(reason = "Expired")
        eventDispatcher.sendEvent(
            SageEvent.ShowSnackbar(
                message = stringProvider.getString(snackbar.message),
                withDismissAction = false,
                actionDetails = SageEvent.ShowSnackbar.SnackbarActionDetails(
                    actionSink = this,
                    clickAction = SageAction.KeepScreenOnSnackCtaClicked,
                    clickActionLabel = stringProvider.getString(snackbar.keepOnLabel),
                ),
                source = "TimedWakeLockManager",
            ),
        )
    }

    private fun unlock(reason: String) {
        isLocked = false
        screenOnTimer = null
        screen.setScreenOn(false)
        eventDispatcher.sendEvent(SageEvent.ScreenOnTimerEnded(reason))
    }

    companion object {
        val DURATION_SCREEN_ON = 10.minutes
    }
}

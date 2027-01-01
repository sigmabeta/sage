package net.sigmabeta.sage.ui.viewer

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.appcomm.SageEvent
import net.sigmabeta.sage.coroutines.SageDispatchers
import net.sigmabeta.sage.wakelocks.WakeLockManager
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

/**
 * What the viewer's composables draw their controls from.
 *
 * @property buttonsVisible whether the Turn buttons are shown rather than faded out.
 * @property isZoomed whether the strip is zoomed in, which hides the Turn buttons.
 * @property keepScreenOn the app's setting; null until it has loaded.
 */
data class ViewerControlsState(
    val buttonsVisible: Boolean = true,
    val isZoomed: Boolean = false,
    val keepScreenOn: Boolean? = null,
)

/**
 * How long the controls stay before they hide by themselves.
 *
 * @property barsShown the app's bars, from the viewer opening or the bars being shown again.
 * @property buttonsShown the Turn buttons, from the bars hiding, a Turn or the end of a zoom.
 */
data class ViewerTimings(
    val barsShown: Duration = 1_500.milliseconds,
    val buttonsShown: Duration = 1.seconds,
)

/**
 * The rules of a full-screen viewer's controls: when the app's bars and the Turn buttons hide and come
 * back, and when the screen is kept on. It draws nothing; a viewer's view model owns one, passes it
 * every action and event it gets, and shows its [state].
 *
 * - The bars hide [ViewerTimings.barsShown] after the viewer is shown, and a tap brings them back. It
 *   asks for both with [SageEvent.HideUiChrome] and [SageEvent.ShowUiChrome], and follows what the app
 *   answers with [SageEvent.SystemBarsBecameHidden] and [SageEvent.SystemBarsBecameShown] (see
 *   [UiChromeVisibility]).
 * - The Turn buttons fade [ViewerTimings.buttonsShown] after the bars hide. The bars coming back, a
 *   Turn and the end of a zoom show them again.
 * - While the viewer is shown and the app's setting is on, the screen is kept on through
 *   [wakeLockManager], asked again at each thing the reader does. It is released when the viewer is
 *   paused or closed, another route is shown, or the setting is turned off.
 *
 * Call every method on the main thread. The time is counted on `dispatchers.computation`, so a test
 * with its own dispatcher runs on virtual time.
 *
 * @param scope the view model's scope.
 * @param keepScreenOn the app's setting, collected on `dispatchers.disk`.
 * @param sendEvent sends an event to the app's event bus.
 * @param ownsRoute whether a route the shell reports ([SageEvent.NavigateSuccessTo]) is this viewer's
 *   own. Any other route means the viewer has closed, even while its exit animation still composes it.
 */
class ViewerControls(
    private val scope: CoroutineScope,
    private val dispatchers: SageDispatchers,
    private val wakeLockManager: WakeLockManager,
    keepScreenOn: Flow<Boolean>,
    private val sendEvent: (SageEvent) -> Unit,
    private val ownsRoute: (String) -> Boolean = { true },
    private val timings: ViewerTimings = ViewerTimings(),
) {
    private val mutableState = MutableStateFlow(ViewerControlsState())

    val state: StateFlow<ViewerControlsState> = mutableState.asStateFlow()

    private var barsTimer: Job? = null
    private var buttonsTimer: Job? = null

    /** Between Resume and Pause. */
    private var isResumed = false

    /** Whether the viewer's route is the one the shell shows; false as soon as it closes. */
    private var isTop = false

    /** Identifies this viewer as the screen-on lock's owner without the lock retaining it. */
    private val wakeLockOwner = Any()

    /** Whether the viewer is the resumed screen on top; only then does it hide the bars or hold the screen on. */
    val isShown: Boolean get() = isResumed && isTop

    init {
        scope.launch(dispatchers.main) {
            keepScreenOn.distinctUntilChanged().flowOn(dispatchers.disk).collect(::onKeepScreenOn)
        }
    }

    /** Handles [SageAction.Resume], [SageAction.Pause] and every [ViewerAction]; ignores the rest. */
    fun handleAction(action: SageAction) {
        when (action) {
            is SageAction.Resume -> resume()
            is SageAction.Pause -> pause()
            is ViewerAction.ScreenTapped -> onScreenTapped()
            is ViewerAction.StripMoved -> keepScreenOnIfWanted()
            is ViewerAction.TurnButtonTapped, is ViewerAction.TurnKeyPressed -> showButtonsForAWhile()
            is ViewerAction.ZoomChanged -> onZoomChanged(action.isZoomed)
        }
    }

    /** Handles the shell's route reports and the bars' changes; ignores the rest. */
    fun handleEvent(event: SageEvent) {
        when (event) {
            is SageEvent.NavigateSuccessTo -> onRouteShown(ownsRoute(event.destination))

            is SageEvent.SystemBarsBecameHidden -> if (isShown) startButtonsTimer()

            is SageEvent.SystemBarsBecameShown -> if (isShown) {
                startBarsTimer()
                showButtons()
            }
        }
    }

    /** Stops the timers and lets the screen sleep. Call it when the view model is cleared. */
    fun close() {
        isTop = false
        pause()
    }

    private fun resume() {
        isResumed = true
        isTop = true
        onShown()
    }

    private fun pause() {
        isResumed = false
        onHidden()
    }

    private fun onRouteShown(isOwn: Boolean) {
        if (isOwn == isTop) return
        isTop = isOwn
        when {
            !isOwn -> onHidden()
            isResumed -> onShown()
        }
    }

    private fun onShown() {
        startBarsTimer()
        keepScreenOnIfWanted()
    }

    private fun onHidden() {
        barsTimer?.cancel()
        buttonsTimer?.cancel()
        wakeLockManager.allowScreenOff(wakeLockOwner)
    }

    private fun onKeepScreenOn(wanted: Boolean) {
        mutableState.update { it.copy(keepScreenOn = wanted) }
        if (wanted) keepScreenOnIfWanted() else wakeLockManager.allowScreenOff(wakeLockOwner)
    }

    private fun onScreenTapped() {
        keepScreenOnIfWanted()
        sendEvent(SageEvent.ShowUiChrome)
    }

    private fun onZoomChanged(isZoomed: Boolean) {
        mutableState.update { it.copy(isZoomed = isZoomed) }
        if (isZoomed) keepScreenOnIfWanted() else showButtonsForAWhile()
    }

    private fun showButtonsForAWhile() {
        keepScreenOnIfWanted()
        showButtons()
        startButtonsTimer()
    }

    private fun showButtons() = mutableState.update { it.copy(buttonsVisible = true) }

    private fun keepScreenOnIfWanted() {
        if (isShown && state.value.keepScreenOn == true) wakeLockManager.keepScreenOn(wakeLockOwner)
    }

    private fun startBarsTimer() {
        barsTimer?.cancel()
        barsTimer = after(timings.barsShown) { if (isShown) sendEvent(SageEvent.HideUiChrome) }
    }

    private fun startButtonsTimer() {
        buttonsTimer?.cancel()
        buttonsTimer = after(timings.buttonsShown) { mutableState.update { it.copy(buttonsVisible = false) } }
    }

    /** Runs [block] on main once [duration] has passed, unless the returned job is cancelled first. */
    private fun after(duration: Duration, block: () -> Unit): Job = scope.launch(dispatchers.computation) {
        delay(duration)
        withContext(dispatchers.main) { block() }
    }
}

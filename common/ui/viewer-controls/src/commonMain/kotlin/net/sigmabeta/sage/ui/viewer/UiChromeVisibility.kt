package net.sigmabeta.sage.ui.viewer

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import net.sigmabeta.sage.appcomm.EventDispatcher
import net.sigmabeta.sage.appcomm.EventSink
import net.sigmabeta.sage.appcomm.SageEvent

/**
 * Whether the app's bars are shown, as [SageEvent.HideUiChrome] and [SageEvent.ShowUiChrome] ask.
 * Each change is answered with [SageEvent.SystemBarsBecameHidden] or [SageEvent.SystemBarsBecameShown];
 * a request for what already holds is not. The bars also come back when the shell reports another route
 * ([SageEvent.NavigateSuccessTo]), so no screen has to undo what the viewer asked for.
 *
 * One per app: register it with [eventDispatcher] when the app starts. Only the viewer acts on it (see
 * [ViewerChrome]), so the bars of every other screen stay whatever it says. Events must arrive on the
 * main thread. An app whose navigation already keeps this state doesn't need it.
 */
class UiChromeVisibility(private val eventDispatcher: EventDispatcher) : EventSink {
    private val mutableVisible = MutableStateFlow(true)

    val visible: StateFlow<Boolean> = mutableVisible.asStateFlow()

    override fun sendEvent(event: SageEvent) {
        when (event) {
            is SageEvent.ShowUiChrome, is SageEvent.NavigateSuccessTo ->
                change(visible = true, report = SageEvent.SystemBarsBecameShown)

            is SageEvent.HideUiChrome -> change(visible = false, report = SageEvent.SystemBarsBecameHidden)
        }
    }

    private fun change(visible: Boolean, report: SageEvent) {
        if (mutableVisible.compareAndSet(expect = !visible, update = visible)) eventDispatcher.sendEvent(report)
    }
}

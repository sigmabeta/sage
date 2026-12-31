package net.sigmabeta.sage.ui.viewer

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import net.sigmabeta.sage.appcomm.EventDispatcher
import net.sigmabeta.sage.appcomm.EventSink
import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.appcomm.SageEvent
import net.sigmabeta.sage.coroutines.SageDispatchers
import net.sigmabeta.sage.wakelocks.WakeLockManager

/** An app's event bus with the app's bars on it, on virtual time. */
@OptIn(ExperimentalCoroutinesApi::class)
internal class ViewerFixture(private val test: TestScope, dispatcher: CoroutineDispatcher) {
    private val dispatchers = SageDispatchers(dispatcher, dispatcher, dispatcher, dispatcher)
    val bus = RecordingBus()
    val bars = UiChromeVisibility(bus).also(bus::addEventSink)
    val lock = RecordingWakeLockManager()

    /** A viewer on the route [route], listening to the bus as an app's view model does. */
    fun viewer(
        route: String = VIEWER,
        keepScreenOn: Flow<Boolean> = flowOf(false),
        timings: ViewerTimings = ViewerTimings(),
    ) = ViewerControls(
        scope = test.backgroundScope,
        dispatchers = dispatchers,
        wakeLockManager = lock,
        keepScreenOn = keepScreenOn,
        sendEvent = bus.sendEvent,
        ownsRoute = { it == route },
        timings = timings,
    ).also { controls -> bus.addEventSink(controls::handleEvent) }

    fun resumed(route: String = VIEWER, keepScreenOn: Flow<Boolean> = flowOf(false)): ViewerControls =
        viewer(route, keepScreenOn).also { it.handleAction(SageAction.Resume) }

    fun pass(millis: Long) {
        test.advanceTimeBy(millis)
        test.runCurrent()
    }

    companion object {
        const val VIEWER = "viewer/1"
    }
}

/** Runs [block] with a [ViewerFixture] on one virtual clock. */
internal fun viewerTest(block: ViewerFixture.() -> Unit) {
    val dispatcher = StandardTestDispatcher()
    runTest(dispatcher) { ViewerFixture(this, dispatcher).block() }
}

/** Fans each event out to its sinks at once, and remembers it. */
internal class RecordingBus : EventDispatcher {
    private val sinks = mutableListOf<EventSink>()
    val sent = mutableListOf<SageEvent>()

    override val sendEvent: (SageEvent) -> Unit = { event ->
        sent += event
        sinks.toList().forEach { it.sendEvent(event) }
    }

    override fun addEventSink(sink: EventSink) {
        sinks += sink
    }

    override fun removeEventSink(sink: EventSink) {
        sinks -= sink
    }
}

/** A [WakeLockManager] with the real one's single-owner rule, counting the requests to keep the screen on. */
internal class RecordingWakeLockManager : WakeLockManager {
    var owner: Any? = null
        private set
    var keeps = 0
        private set
    val isOn: Boolean get() = owner != null

    override fun keepScreenOn(owner: Any) {
        keeps++
        this.owner = owner
    }

    override fun allowScreenOff(owner: Any) {
        if (this.owner === owner) this.owner = null
    }
}

package net.sigmabeta.sage.wakelocks

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Runnable
import kotlinx.coroutines.launch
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
import net.sigmabeta.sage.testing.FakeStringProvider
import net.sigmabeta.sage.ui.SageStringId
import kotlin.coroutines.CoroutineContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.time.Duration.Companion.milliseconds

@OptIn(ExperimentalCoroutinesApi::class)
class TimedWakeLockManagerTest {
    private val background = StandardTestDispatcher()
    private val main = FlaggingDispatcher(background)
    private val bus = MainRecordingEventDispatcher(main)
    private val screen = mutableListOf<Boolean>()
    private val ownerA = Any()
    private val ownerB = Any()

    private val started = SageEvent.ScreenOnTimerStarted
    private val expired = SageEvent.ScreenOnTimerEnded(reason = "Expired")
    private val disabled = SageEvent.ScreenOnTimerEnded(reason = "Disabled")

    private fun TestScope.manager() = TimedWakeLockManager(
        screen = { screen += it },
        eventDispatcher = bus,
        coroutineScope = backgroundScope,
        dispatchers = SageDispatchers(background, background, background, main),
        stringProvider = FakeStringProvider.ids(),
        snackbar = ScreenOffSnackbar(TestStringId.SCREEN_OFF, TestStringId.KEEP_ON),
    )

    /** Calls [block] from a background thread's dispatcher and lets everything due now run. */
    private fun TestScope.inBackground(block: () -> Unit) {
        launch(background) { block() }
        runCurrent()
    }

    private fun TestScope.passTimer() {
        advanceTimeBy(TimedWakeLockManager.DURATION_SCREEN_ON + 1.milliseconds)
        runCurrent()
    }

    @Test
    fun `the screen stays on for ten minutes and then may sleep`() = runTest(background) {
        val manager = manager()

        inBackground { manager.keepScreenOn(ownerA) }
        assertEquals(listOf<SageEvent>(started), bus.sent)
        assertEquals(listOf(true), screen)

        advanceTimeBy(599_999.milliseconds)
        runCurrent()
        assertEquals(listOf<SageEvent>(started), bus.sent)
        assertEquals(listOf(true), screen)

        advanceTimeBy(2.milliseconds)
        runCurrent()
        assertEquals(listOf(true, false), screen)
        assertEquals(3, bus.sent.size, "sent: ${bus.sent}")
        assertEquals(expired, bus.sent[1])
        val snackbar = assertIs<SageEvent.ShowSnackbar>(bus.sent[2])
        assertEquals("SCREEN_OFF", snackbar.message)
        assertEquals("KEEP_ON", snackbar.actionDetails?.clickActionLabel)
        assertEquals(listOf(true, true, true), bus.onMain)
    }

    @Test
    fun `asking again starts the ten minutes again`() = runTest(background) {
        val manager = manager()

        inBackground { manager.keepScreenOn(ownerA) }
        advanceTimeBy(400_000.milliseconds)
        inBackground { manager.keepScreenOn(ownerA) }
        advanceTimeBy(400_000.milliseconds)
        runCurrent()

        assertEquals(listOf<SageEvent>(started, started), bus.sent)
    }

    @Test
    fun `A releasing after B kept neither ends nor cancels B's timer`() = runTest(background) {
        val manager = manager()

        inBackground { manager.keepScreenOn(ownerA) }
        inBackground { manager.keepScreenOn(ownerB) }
        inBackground { manager.allowScreenOff(ownerA) }
        assertEquals(listOf<SageEvent>(started, started), bus.sent, "A's release ended B's lock")
        assertEquals(false, false in screen)

        passTimer()
        assertEquals(4, bus.sent.size, "B's timer was cancelled: ${bus.sent}")
        assertEquals(expired, bus.sent[2])
        assertIs<SageEvent.ShowSnackbar>(bus.sent[3])
    }

    @Test
    fun `releasing the current owner lets the screen sleep once`() = runTest(background) {
        val manager = manager()

        inBackground { manager.keepScreenOn(ownerA) }
        inBackground { manager.keepScreenOn(ownerB) }
        inBackground { manager.allowScreenOff(ownerB) }
        assertEquals(listOf(started, started, disabled), bus.sent)
        assertEquals(false, screen.last())
        assertEquals(listOf(true, true, true), bus.onMain)

        inBackground { manager.allowScreenOff(ownerB) }
        // B's release dropped B as owner, so A's late release does nothing either.
        inBackground { manager.allowScreenOff(ownerA) }
        passTimer()
        assertEquals(3, bus.sent.size, "a stale release or timer sent another event: ${bus.sent}")
    }

    @Test
    fun `the snackbar action restarts the expired timer for the owner still shown`() = runTest(background) {
        val manager = manager()
        inBackground { manager.keepScreenOn(ownerA) }
        passTimer()

        inBackground { manager.sendAction(SageAction.KeepScreenOnSnackCtaClicked) }
        assertEquals(4, bus.sent.size, "the snackbar action did not restart: ${bus.sent}")
        assertEquals(started, bus.sent[3])
        assertEquals(true, screen.last())
        passTimer()
        assertEquals(expired, bus.sent[4])

        // Releasing after the timer expired drops the owner without reporting another end.
        inBackground { manager.allowScreenOff(ownerA) }
        inBackground { manager.sendAction(SageAction.KeepScreenOnSnackCtaClicked) }
        assertEquals(6, bus.sent.size, "the released owner's timer restarted: ${bus.sent}")
    }
}

private enum class TestStringId : SageStringId { SCREEN_OFF, KEEP_ON }

/** Runs each block on [delegate] and tells whether a block of its own is running right now. */
private class FlaggingDispatcher(private val delegate: CoroutineDispatcher) : CoroutineDispatcher() {
    var running = false
        private set

    override fun dispatch(context: CoroutineContext, block: Runnable) {
        delegate.dispatch(
            context,
            Runnable {
                running = true
                try {
                    block.run()
                } finally {
                    running = false
                }
            },
        )
    }
}

/** Records each event sent and whether it arrived on [main]. */
private class MainRecordingEventDispatcher(private val main: FlaggingDispatcher) : EventDispatcher {
    val sent = mutableListOf<SageEvent>()
    val onMain = mutableListOf<Boolean>()

    override val sendEvent: (SageEvent) -> Unit = {
        sent += it
        onMain += main.running
    }

    override fun addEventSink(sink: EventSink) = Unit

    override fun removeEventSink(sink: EventSink) = Unit
}

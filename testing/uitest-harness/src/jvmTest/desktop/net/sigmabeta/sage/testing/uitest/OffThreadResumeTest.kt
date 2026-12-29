package net.sigmabeta.sage.testing.uitest

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableIntState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import net.sigmabeta.sage.testing.withMainDispatcher
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import javax.swing.SwingUtilities
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Desktop only: the content runs on the UI thread, whatever thread resumes it, and the test can wait for it. */
@OptIn(ExperimentalTestApi::class)
class OffThreadResumeTest {
    private val log = CopyOnWriteArrayList<String>()
    private val offUiThread = CopyOnWriteArrayList<String>()
    private val go = MutableStateFlow(false)

    /** Applying a snapshot updates the layers that read it at once, while the UI thread is reading for others. */
    @Test
    fun aWorkerMayEmitDuringLayoutToAnEffectThatAppliesASnapshot() =
        emitDuringLayout { Snapshot.withMutableSnapshot(it) }

    @Test
    fun aWorkerMayEmitDuringLayoutToAnEffectThatWritesState() = emitDuringLayout { it() }

    @Test
    fun waitingForIdleWaitsForWhatAnotherThreadResumed() {
        val emitted = MutableStateFlow(0)
        var shown = 0
        Run().host(content = {
            LaunchedEffect(Unit) {
                emitted.collect {
                    noteThread("collector")
                    shown = it
                }
            }
        }) {
            onScene {
                repeat(EMISSIONS) {
                    if (it % 2 == 0) emitted.value++ else onWorker { emitted.value++ }
                    waitForIdle()
                    assertEquals(emitted.value, shown)
                }
            }
        }

        assertEquals(emptyList(), offUiThread)
    }

    @Test
    fun waitingForIdleWaitsForWhatAResumedEffectResumes() = waitForAChain { }

    /** Compose does not wait for coroutines while the clock is held, and would return before they ran. */
    @Test
    fun waitingForIdleWaitsWhileTheClockIsHeldToo() = waitForAChain { mainClock.autoAdvance = false }

    @Test
    fun waitingForIdleOnTheUiThreadRunsWhatWaitsForThatThread() {
        Run().host(content = { Effect { log += "collected" } }) {
            onScene {
                mainClock.autoAdvance = false
                runOnUiThread {
                    onWorker { go.value = true }
                    waitForIdle()
                    log += "waited"
                }
            }
        }

        assertEquals(listOf("collected", "waited"), log)
    }

    /** A wait looks at the scene once more after posted work, which costs a frame unless the clock has moved since. */
    @Test
    fun waitingForIdleLeavesTheClockWhereTheTestMovedItTo() {
        Run().host(content = { Effect { log += "collected" } }) {
            onScene {
                onWorker { go.value = true }
                mainClock.advanceTimeByFrame()
                assertEquals(listOf("collected"), log)
                val movedTo = mainClock.currentTime
                waitForIdle()
                assertEquals(movedTo, mainClock.currentTime)
            }
        }
    }

    @Test
    fun anEffectResumedByAnotherThreadGoesOnBeforeWhatItResumes() {
        orderOf {
            go.value = true
            waitForIdle()
        }
    }

    @Test
    fun anEffectResumedWhileTheClockMovesGoesOnBeforeWhatItResumes() {
        orderOf {
            runOnUiThread {
                onWorker { go.value = true }
                mainClock.advanceTimeByFrame()
            }
        }
    }

    @Test
    fun anEffectThatFailsAfterAnotherThreadResumedItFailsTheNextWait() {
        var waited = false
        val thrown = assertFails {
            Run().host(content = { Effect { error(BOOM) } }) {
                onScene {
                    onWorker { go.value = true }
                    waitForIdle()
                    waited = true
                }
            }
        }

        assertEquals(BOOM, generateSequence(thrown) { it.cause }.last().message)
        assertFalse(waited, "waiting for idle returned")
    }

    @Test
    fun anEffectThatFailsAsTheTestEndsFailsTheTest() {
        val thrown = assertFails {
            Run().host(content = { Effect { error(BOOM) } }) { onWorker { go.value = true } }
        }

        assertEquals(BOOM, generateSequence(thrown) { it.cause }.last().message)
    }

    @Test
    fun whatIsResumedAsTheTestEndsRunsBeforeTheNextTest() {
        Run().host(content = {
            Effect {
                Thread.sleep(SLOW_MS)
                log += "collected"
            }
        }) { onWorker { go.value = true } }

        assertEquals(listOf("collected"), log)
    }

    @Test
    fun aDelayTakesItsVirtualTimeAndEndsOnTheUiThread() {
        Run().host(content = {
            Effect {
                delay(DELAY_MS)
                noteThread("after the delay")
                log += "delayed"
            }
        }) {
            onScene {
                mainClock.autoAdvance = false
                go.value = true
                waitForIdle()
                mainClock.advanceTimeBy(DELAY_MS - 1, ignoreFrameDuration = true)
                assertEquals(emptyList(), log)
                mainClock.advanceTimeBy(1, ignoreFrameDuration = true)
                assertEquals(listOf("delayed"), log)
            }
        }

        assertEquals(emptyList(), offUiThread)
    }

    @Test
    fun eachFrameOfTheClockResumesTheFrameLoopOnce() {
        val frames = CopyOnWriteArrayList<Long>()
        Run().host(content = {
            Effect {
                repeat(FRAMES) { frames += withFrameNanos { it } / NANOS_PER_MS }
                noteThread("frame loop")
            }
        }) {
            onScene {
                mainClock.autoAdvance = false
                go.value = true
                waitForIdle()
                assertEquals(emptyList(), frames)
                repeat(FRAMES) {
                    mainClock.advanceTimeByFrame()
                    assertEquals(it + 1, frames.size)
                }
            }
        }

        assertEquals(List(FRAMES) { frames.first() + it * FRAME_MS }, frames)
        assertEquals(emptyList(), offUiThread)
    }

    /** As it does with Compose's own dispatcher, so a test can hold both with one clock. */
    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun theSceneSharesTheClockOfATestMainDispatcher() = withMainDispatcher { main ->
        Run().host {
            onScene {
                mainClock.advanceTimeBy(DELAY_MS)
                assertTrue(mainClock.currentTime >= DELAY_MS)
                assertEquals(mainClock.currentTime, main.scheduler.currentTime)
            }
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun aDelayEndsOnTheUiThreadWhateverThreadMovesTheClock() = withMainDispatcher { main ->
        Run().host(content = {
            Effect {
                delay(DELAY_MS)
                noteThread("after the delay")
                log += "delayed"
            }
        }) {
            onScene {
                mainClock.autoAdvance = false
                go.value = true
                waitForIdle()
            }
            main.scheduler.advanceTimeBy(DELAY_MS + 1)
            assertEquals(listOf("delayed"), log)
        }

        assertEquals(emptyList(), offUiThread)
    }

    /** A worker emits while the UI thread measures; [write] makes the change a layer reads. */
    private fun emitDuringLayout(write: (() -> Unit) -> Unit) {
        val emitted = MutableStateFlow(1f)
        val armed = AtomicBoolean()
        val remeasure = mutableIntStateOf(0)
        var drawnAlpha = 0f
        Run().host(content = {
            var shown by remember { mutableFloatStateOf(1f) }
            LaunchedEffect(Unit) {
                emitted.collect {
                    noteThread("collector")
                    write { shown = it }
                }
            }
            Box(
                Modifier.size(10.dp).graphicsLayer {
                    noteThread("layer")
                    drawnAlpha = shown
                    alpha = shown
                },
            )
            Measured(remeasure) { if (armed.getAndSet(false)) onWorker { emitted.value = 0.5f } }
        }) {
            onScene {
                runOnUiThread {
                    armed.set(true)
                    remeasure.intValue++
                }
                waitForIdle()
            }
        }

        assertFalse(armed.get(), "never measured")
        assertEquals(0.5f, drawnAlpha)
        assertEquals(emptyList(), offUiThread)
    }

    @Composable
    private fun Measured(remeasure: MutableIntState, whileMeasuring: () -> Unit) = Box(
        Modifier.layout { measurable, constraints ->
            remeasure.intValue
            whileMeasuring()
            val placeable = measurable.measure(constraints)
            layout(placeable.width, placeable.height) { placeable.place(0, 0) }
        }.size(10.dp),
    )

    /** One effect resumes the next, and the last is slow, so a wait that is too short misses it. */
    private fun waitForAChain(setUp: ComposeUiTest.() -> Unit) {
        val second = MutableStateFlow(0)
        var finished = 0
        Run().host(content = {
            LaunchedEffect(Unit) { go.collect { if (it) second.value++ } }
            LaunchedEffect(Unit) {
                second.collect {
                    if (it > 0) Thread.sleep(SLOW_MS)
                    finished = it
                }
            }
        }) {
            onScene {
                setUp()
                repeat(CHAINS) {
                    onWorker { go.value = true }
                    waitForIdle()
                    assertEquals(it + 1, finished)
                    onWorker { go.value = false }
                    waitForIdle()
                }
            }
        }
    }

    /** Asserts that an effect waiting for `go`, once [resume] sets it, ends its work before the one it resumes runs. */
    private fun orderOf(resume: ComposeUiTest.() -> Unit) {
        val emitted = MutableStateFlow(false)
        Run().host(content = {
            LaunchedEffect(Unit) {
                emitted.first { it }
                log += "collected"
            }
            Effect {
                log += "emits"
                emitted.value = true
                log += "goes on"
            }
        }) { onScene(resume) }

        assertEquals(listOf("emits", "goes on", "collected"), log)
    }

    /** Runs [work] in the content once `go` is set. */
    @Composable
    private fun Effect(work: suspend () -> Unit) = LaunchedEffect(Unit) {
        go.first { it }
        work()
    }

    private fun noteThread(what: String) {
        if (!SwingUtilities.isEventDispatchThread()) offUiThread += "$what on ${Thread.currentThread().name}"
    }

    private fun onWorker(block: () -> Unit) {
        val worker = thread(name = "worker", block = block)
        worker.join(STUCK_MS)
        check(!worker.isAlive) { "the worker is stuck" }
    }

    private companion object {
        const val BOOM = "boom"
        const val EMISSIONS = 500
        const val CHAINS = 10
        const val FRAMES = 3
        const val FRAME_MS = 16L
        const val DELAY_MS = 160L
        const val NANOS_PER_MS = 1_000_000L
        const val SLOW_MS = 20L
        const val STUCK_MS = 5_000L
    }
}

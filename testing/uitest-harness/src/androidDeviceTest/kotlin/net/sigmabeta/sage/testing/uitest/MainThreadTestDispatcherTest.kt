package net.sigmabeta.sage.testing.uitest

import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.test.ExperimentalTestApi
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Runnable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.yield
import java.util.Collections
import kotlin.concurrent.thread
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.test.Test
import kotlin.test.assertEquals

/** Device only: what the dispatcher does beyond the order `EffectOrderTest` holds both targets to. */
@OptIn(ExperimentalTestApi::class)
class MainThreadTestDispatcherTest {
    private val log = Collections.synchronizedList(mutableListOf<String>())
    private val dispatcher = MainThreadTestDispatcher()

    private fun dispatch(block: () -> Unit) = dispatcher.dispatch(EmptyCoroutineContext, Runnable(block))

    @Test
    fun aBlockThatThrowsIsReportedAndLosesNothingBehindIt() {
        val reporter = CoroutineExceptionHandler { _, thrown -> log += "reported ${thrown.message}" }
        onMainThread {
            dispatcher.dispatch(
                reporter,
                Runnable {
                    dispatch { log += "behind" }
                    dispatcher.dispatch(reporter, Runnable { error("second") })
                    dispatch { log += "last" }
                    error("first")
                },
            )
            log += "returned"
            dispatch { log += "later" }
        }

        assertEquals(listOf("reported first", "behind", "reported second", "last", "returned", "later"), log)
    }

    @Test
    fun aBlockThatRunsItsOwnLooperLetsTheOthersRun() {
        onMainThread {
            dispatch {
                dispatch { log += "resumed here" }
                thread { dispatch { log += "resumed elsewhere" } }.join()
                log += "loops"
                loopMainThreadUntil { log.size == ALL_BUT_THE_LAST }
                log += "goes on"
            }
        }

        assertEquals(setOf("resumed here", "resumed elsewhere"), log.subList(1, ALL_BUT_THE_LAST).toSet())
        assertEquals("loops", log.first())
        assertEquals("goes on", log.last())
    }

    @Test
    fun aWaitingBlockThatRunsItsOwnLooperLetsTheOthersRun() {
        onMainThread {
            dispatch {
                dispatch {
                    log += "second loops"
                    loopMainThreadUntil { "third" in log }
                    log += "second goes on"
                }
                dispatch { log += "third" }
                log += "first loops"
                loopMainThreadUntil { "second goes on" in log }
                log += "first goes on"
            }
        }

        assertEquals(listOf("first loops", "second loops", "third", "second goes on", "first goes on"), log)
    }

    @Test
    fun workFromAnotherThreadWaitsForTheRunningBlockAndWhatItResumed() {
        onMainThread {
            dispatch {
                thread { dispatch { log += "elsewhere" } }.join()
                dispatch { log += "here" }
                log += "running"
            }
        }
        onMainThread { }

        assertEquals(listOf("running", "here", "elsewhere"), log)
    }

    /** Compose resumes what waited for a frame as one batch on a device, so nothing they resume cuts in. */
    @Test
    fun whatAFrameResumesAllRunsBeforeWhatThatResumes() {
        val go = MutableStateFlow(false)
        val emitted = MutableStateFlow(false)
        Run().host(content = {
            LaunchedEffect(Unit) {
                emitted.first { it }
                log += "collected"
            }
            repeat(2) { effect ->
                LaunchedEffect(Unit) {
                    go.first { it }
                    withFrameNanos {}
                    log += "frame $effect"
                    emitted.value = true
                    yield()
                    log += "after $effect"
                }
            }
        }) {
            onScene {
                runOnUiThread { go.value = true }
                waitForIdle()
            }
        }

        assertEquals(listOf("frame 0", "frame 1", "collected", "after 0", "after 1"), log)
    }

    @Test
    fun yieldSuspendsEvenWhenNothingWaits() {
        val go = MutableStateFlow(false)
        Run().host(content = {
            LaunchedEffect(Unit) {
                go.first { it }
                launch(start = CoroutineStart.UNDISPATCHED) {
                    yield()
                    log += "child"
                }
                log += "parent"
            }
        }) {
            onScene {
                runOnUiThread { go.value = true }
                waitForIdle()
            }
        }

        assertEquals(listOf("parent", "child"), log)
    }

    /** The desktop resumes the collector on the emitting thread, so a loop like this one would see it there. */
    @Test
    fun anEffectThatOnlyYieldsHoldsBackWhatAnotherThreadResumed() {
        val go = MutableStateFlow(false)
        val emitted = MutableStateFlow(false)
        Run().host(content = {
            LaunchedEffect(Unit) {
                emitted.first { it }
                log += "collected"
            }
            LaunchedEffect(Unit) {
                go.first { it }
                thread { emitted.value = true }.join()
                repeat(YIELDS) { yield() }
                log += "yielded"
            }
        }) {
            onScene {
                runOnUiThread { go.value = true }
                waitForIdle()
            }
        }

        assertEquals(listOf("yielded", "collected"), log)
    }

    private var loops = 0

    /**
     * Runs the main looper inside the current message until [done], checked after what is already posted, or for
     * [MAX_TURNS]. Only the innermost loop checks, because quitting takes an exception out of `Looper.loop`.
     */
    private fun loopMainThreadUntil(done: () -> Boolean) {
        class Quit : RuntimeException()

        val handler = Handler(Looper.getMainLooper())
        val loop = ++loops
        var turns = 0
        val check = object : Runnable {
            override fun run() {
                if (loop == loops && (done() || turns++ == MAX_TURNS)) throw Quit()
                handler.post(this)
            }
        }
        handler.post(check)
        try {
            Looper.loop()
        } catch (_: Quit) {
            return
        } finally {
            loops--
        }
    }

    private companion object {
        const val ALL_BUT_THE_LAST = 3
        const val MAX_TURNS = 100
        const val YIELDS = 1_000
    }
}

package net.sigmabeta.sage.testing.uitest

import android.os.Looper
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Duration.Companion.seconds

/** Device only: content composes and runs its effects on the main thread, whatever thread emits its state. */
@OptIn(ExperimentalTestApi::class)
class MainThreadTest {
    private val emitted = MutableStateFlow(0)
    private val shown = MutableStateFlow(0)
    private val offMain = AtomicInteger()
    private val firstFailure = AtomicReference<Throwable>()

    @Test
    fun aBackgroundEmissionRecomposesOnTheMainThread() {
        val outcome = runCatching {
            Run().host(content = { MainThreadOnly() }) {
                emitFromTheBackgroundWhileTheClockRuns()
                waitForContent("Value $EMISSIONS")
            }
        }

        // First, because a frame off the main thread can also break the scene, which then fails its own way.
        firstFailure.get()?.let { throw AssertionError("Composed off the main thread", it) }
        outcome.getOrThrow()
    }

    @Test
    fun aBackgroundEmissionResumesAnEffectOnTheMainThread() {
        Run().host(content = { CollectingEffect() }) {
            runBlocking(Dispatchers.Default) { emitted.value = 1 }
            onScene { waitForIdle() }
            assertEquals(1, shown.value)
        }

        assertEquals(0, offMain.get(), "resumes off the main thread")
    }

    @Test
    fun aMainThreadEmissionResumesAnEffectAtOnce() {
        Run().host(content = { CollectingEffect() }) {
            onScene {
                runOnUiThread {
                    emitted.value = 1
                    assertEquals(1, shown.value, "the effect was queued")
                }
            }
        }
    }

    /** Adds a lifecycle observer as it composes, as a navigator does for each new screen. */
    @Composable
    private fun MainThreadOnly() {
        val value by emitted.collectAsState()
        requireMainThread(value)
        Text("Value $value")
        SideEffect { shown.value = value }
    }

    /** A composition that threw would end the scene, so the first failure is kept for the test to throw. */
    private fun requireMainThread(value: Int) {
        val owner = object : LifecycleOwner {
            override val lifecycle: Lifecycle = LifecycleRegistry(this)
        }
        runCatching { owner.lifecycle.addObserver(object : DefaultLifecycleObserver {}) }.onFailure {
            firstFailure.compareAndSet(null, IllegalStateException("Composing value $value", it))
        }
    }

    @Composable
    private fun CollectingEffect() {
        LaunchedEffect(Unit) {
            emitted.collect { value ->
                if (Looper.myLooper() != Looper.getMainLooper()) offMain.incrementAndGet()
                shown.value = value
            }
        }
    }

    /**
     * Emits each value once the last is on screen, while the main thread moves the clock on. The frame
     * that shows a value is then due while the emitting thread is still asking for it, which waiting
     * for idle rarely hits. Stops at the first failure.
     */
    private fun TestScreen.emitFromTheBackgroundWhileTheClockRuns() {
        val scope = CoroutineScope(Dispatchers.Default)
        try {
            val emitter = scope.async {
                for (value in 1..EMISSIONS) {
                    emitted.value = value
                    withTimeout(SHOWN_LIMIT) { shown.first { it >= value } }
                }
            }
            onScene {
                while (emitter.isActive && firstFailure.get() == null) {
                    runOnUiThread { repeat(FRAMES_PER_TURN) { mainClock.advanceTimeByFrame() } }
                }
            }
            if (firstFailure.get() == null) runBlocking { emitter.await() }
        } finally {
            scope.cancel()
        }
    }

    private companion object {
        const val EMISSIONS = 1_000
        const val FRAMES_PER_TURN = 20
        val SHOWN_LIMIT = 10.seconds
    }
}

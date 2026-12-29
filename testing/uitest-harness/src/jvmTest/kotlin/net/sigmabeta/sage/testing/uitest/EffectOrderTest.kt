package net.sigmabeta.sage.testing.uitest

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.test.ExperimentalTestApi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import java.util.Collections
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertEquals

/** The order effects run in when one resumes another. Mirrored, so a device is held to the desktop's. */
@OptIn(ExperimentalTestApi::class)
class EffectOrderTest {
    private val log = Collections.synchronizedList(mutableListOf<String>())
    private val go = MutableStateFlow(false)

    @Test
    fun anEffectThatEmitsGoesOnBeforeTheCollectorRuns() {
        val first = MutableStateFlow(0)
        val second = MutableStateFlow(0)
        val order = orderOf(
            {
                first.first { it == 1 }
                log += "first collected"
                second.value = 1
                log += "first goes on"
            },
            {
                second.first { it == 1 }
                log += "second collected"
            },
            {
                go.first { it }
                log += "emits"
                first.value = 1
                log += "emitter goes on"
            },
        )

        assertEquals(listOf("emits", "emitter goes on", "first collected", "first goes on", "second collected"), order)
    }

    @Test
    fun aLaunchedChildRunsOnceItsParentSuspends() {
        val order = orderOf({
            go.first { it }
            launch {
                log += "child"
                launch { log += "grandchild" }
                log += "child goes on"
            }
            log += "parent goes on"
        })

        assertEquals(listOf("parent goes on", "child", "child goes on", "grandchild"), order)
    }

    @Test
    fun yieldLetsWaitingEffectsRunFirst() {
        val order = orderOf({
            go.first { it }
            launch {
                repeat(3) {
                    log += "child $it"
                    yield()
                }
            }
            launch(start = CoroutineStart.UNDISPATCHED) {
                repeat(3) {
                    log += "undispatched $it"
                    yield()
                }
            }
            log += "parent"
            yield()
            log += "parent goes on"
        })

        val expected = listOf(
            "undispatched 0",
            "parent",
            "child 0",
            "undispatched 1",
            "parent goes on",
            "child 1",
            "undispatched 2",
            "child 2",
        )
        assertEquals(expected, order)
    }

    @Test
    fun anEffectThatBlocksForAnotherLetsItRun() {
        val asked = MutableStateFlow(false)
        val answered = MutableStateFlow(false)
        val order = orderOf(
            {
                asked.first { it }
                log += "answers"
                answered.value = true
            },
            {
                go.first { it }
                asked.value = true
                log += "blocks"
                runBlocking { answered.first { it } }
                log += "goes on"
            },
        )

        assertEquals(listOf("blocks", "answers", "goes on"), order)
    }

    @Test
    fun manyYieldsDoNotNest() {
        val order = orderOf({
            go.first { it }
            repeat(MANY) { yield() }
            log += "yielded"
        })

        assertEquals(listOf("yielded"), order)
    }

    @Test
    fun manyYieldsInScopesOfTheirOwnDoNotNest() {
        val order = orderOf({
            go.first { it }
            repeat(MANY) { coroutineScope { yield() } }
            log += "yielded"
        })

        assertEquals(listOf("yielded"), order)
    }

    @Test
    fun effectsThatResumeEachOtherDoNotNest() {
        val ping = Channel<Int>()
        val pong = Channel<Int>()
        val odd = MutableStateFlow(0)
        val even = MutableStateFlow(0)
        val order = orderOf(
            { for (value in ping) pong.send(value) },
            { odd.collect { if (it in 1 until MANY) even.value = it + 1 } },
            { even.collect { if (it in 1 until MANY) odd.value = it + 1 } },
            {
                go.first { it }
                repeat(MANY) {
                    ping.send(it)
                    pong.receive()
                }
                log += "channels"
                odd.value = 1
                even.first { it == MANY }
                log += "flows"
            },
        )

        assertEquals(listOf("channels", "flows"), order)
    }

    /** The collector's resume waits for the UI thread, which an effect that only yields never lets go of. */
    @Test
    fun anEffectThatOnlyYieldsHoldsBackWhatAnotherThreadResumed() {
        val emitted = MutableStateFlow(false)
        val order = orderOf(
            {
                emitted.first { it }
                log += "collected"
            },
            {
                go.first { it }
                thread { emitted.value = true }.join()
                repeat(YIELDS) { yield() }
                log += "yielded"
            },
        )

        assertEquals(listOf("yielded", "collected"), order)
    }

    /** What [effects], started in that order and all waiting, log once `go` is set on the main thread. */
    private fun orderOf(vararg effects: suspend CoroutineScope.() -> Unit): List<String> {
        Run().host(content = { Effects(effects.asList()) }) {
            onScene {
                runOnUiThread { go.value = true }
                waitForIdle()
            }
        }
        return log.toList()
    }

    @Composable
    private fun Effects(effects: List<suspend CoroutineScope.() -> Unit>) {
        effects.forEach { LaunchedEffect(it, it) }
    }

    private companion object {
        const val MANY = 100_000
        const val YIELDS = 1_000
    }
}

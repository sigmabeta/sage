package net.sigmabeta.sage.list

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import net.sigmabeta.sage.appcomm.LCE
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Real threads rather than virtual time: callers race on the public API without any confinement. */
class PagedWindowConcurrencyTest {
    @Test
    fun `triggers racing from many threads issue one fetch`() = repeat(ROUNDS) {
        withController { controller, fetches, gate ->
            controller.open(PAGE_SIZE)
            gate.complete(Unit)
            controller.windows.first { it.content is LCE.Content }
            gate.hold()
            val before = fetches.get()

            race { thread -> if (thread % 2 == 0) controller.loadMore() else controller.loadPrevious() }
            withTimeout(TIMEOUT_MS) { while (fetches.get() == before) yield() }

            val window = controller.window
            assertTrue(window.loadingMore != window.loadingPrevious)
            gate.complete(Unit)
            controller.awaitIdle()
            assertEquals(before + 1, fetches.get())
        }
    }

    @Test
    fun `racing opens leave one window, and its rows match its offset`() = repeat(ROUNDS) {
        withController { controller, _, gate ->
            gate.complete(Unit)

            race { thread -> controller.open(thread * PAGE_SIZE) }
            controller.awaitIdle()

            val window = controller.window
            assertEquals(rows(window.start until window.start + PAGE_SIZE), (window.content as LCE.Content).data)
        }
    }

    @Test
    fun `opens and triggers racing with completions never duplicate or lose rows`() = repeat(ROUNDS) {
        withController { controller, _, gate ->
            gate.complete(Unit)
            controller.open(START)
            race { thread ->
                val random = Random(thread)
                repeat(CALLS) {
                    when (random.nextInt(8)) {
                        0 -> controller.open(START)
                        in 1..4 -> controller.loadMore()
                        else -> controller.loadPrevious()
                    }
                }
            }
            controller.awaitIdle()

            val window = controller.window
            assertEquals(rows(window.start until window.end), (window.content as LCE.Content).data)
        }
    }

    private fun withController(
        block: suspend (PagedWindowController<Row>, AtomicInteger, Gate) -> Unit,
    ) = runBlocking {
        val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
        val gate = Gate()
        val fetches = AtomicInteger()
        val failures = mutableListOf<Throwable>()
        val controller = PagedWindowController<Row>(scope, OPERATION, PAGE_SIZE, { it.id }) { offset, limit ->
            fetches.incrementAndGet()
            gate.await()
            LCE.Content(rows(offset until offset + limit))
        }
        controller.windows
            .onEach { runCatching { assertNoDuplicateIds(it) }.onFailure { failure -> failures += failure } }
            .launchIn(scope)
        try {
            block(controller, fetches, gate)
            assertNoDuplicateIds(controller.window)
            assertEquals(emptyList<Throwable>(), failures.toList())
        } finally {
            scope.cancel()
        }
    }

    private suspend fun PagedWindowController<Row>.awaitIdle() = withTimeout(TIMEOUT_MS) {
        windows.first { it.content is LCE.Content && !it.loadingMore && !it.loadingPrevious }
    }

    private fun race(action: (thread: Int) -> Unit) {
        val barrier = CyclicBarrier(THREADS)
        List(THREADS) { index ->
            thread {
                barrier.await()
                action(index)
            }
        }.forEach { it.join() }
    }

    private class Gate {
        @Volatile
        private var deferred = CompletableDeferred<Unit>()

        suspend fun await() = deferred.await()

        fun complete(value: Unit) = deferred.complete(value)

        fun hold() {
            deferred = CompletableDeferred()
        }
    }

    private companion object {
        const val ROUNDS = 50
        const val THREADS = 16
        const val CALLS = 50
        const val START = 1_000
        const val TIMEOUT_MS = 10_000L
    }
}

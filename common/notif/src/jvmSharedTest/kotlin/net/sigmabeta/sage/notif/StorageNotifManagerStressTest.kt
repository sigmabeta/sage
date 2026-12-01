package net.sigmabeta.sage.notif

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import net.sigmabeta.sage.logging.BluntHatchet
import net.sigmabeta.sage.storage.common.Storage
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Real threads and real time: these hunt races that the deterministic tests cannot reach, so they
 * repeat many times. A failure here is a real bug, not flakiness.
 */
class StorageNotifManagerStressTest {
    private class ThreadSafeStorage(initial: String?) : Storage {
        private val value = MutableStateFlow(initial)
        private val gate = CompletableDeferred<Unit>()

        val stored: String? get() = value.value

        fun release() = gate.complete(Unit)

        override fun saveString(key: String, value: String) {
            this.value.value = value
        }

        override fun savedStringFlow(key: String): Flow<String?> = flow {
            gate.await()
            emitAll(value)
        }

        override fun saveInt(key: String, value: Int) = error("not used")

        override fun savedIntFlow(key: String): Flow<Int?> = error("not used")
    }

    private fun storedJson(ids: Iterable<Long>, oneTime: Set<Long> = emptySet()) =
        ids.joinToString(prefix = """{"notifs":{""", postfix = "}}", separator = ",") { id ->
            """"$id":{"id":$id,"title":"SCAN_FAILED","description":"d","category":"ERROR",""" +
                """"isOneTime":${id in oneTime}}"""
        }

    private fun idsIn(raw: String?): Set<Long> {
        if (raw == null) return emptySet()
        return Json.parseToJsonElement(raw).jsonObject.getValue("notifs").jsonObject.keys
            .map { it.toLong() }.toSet()
    }

    private fun waitUntil(what: String, check: () -> Boolean) {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
        while (!check()) {
            check(System.nanoTime() < deadline) { "Timed out waiting for $what" }
            Thread.yield()
        }
    }

    /** How long a load of [stored] notifications takes from release to a populated state. */
    private fun typicalLoadNanos(stored: Int): Long {
        val samples = (0 until 7).map {
            val storage = ThreadSafeStorage(storedJson(1L..stored))
            val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
            val manager = createManager(storage, scope, BluntHatchet())
            val begun = System.nanoTime()
            storage.release()
            waitUntil("the calibration load") { manager.notifState.value.notifs.size >= stored }
            scope.cancel()
            System.nanoTime() - begun
        }
        return samples.sorted()[samples.size / 2]
    }

    @Test
    fun `a removal racing the end of the load is never lost`() {
        val stored = 1500
        val target = 1L
        val expected = (2L..stored).toSet()
        val loadNanos = typicalLoadNanos(stored)
        var lost = 0

        repeat(RACE_ITERATIONS) {
            val storage = ThreadSafeStorage(storedJson(1L..stored))
            val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
            val manager = createManager(storage, scope, BluntHatchet())

            // Removes at a random point of a typical load, so some land in the merge.
            val delay = Random.nextLong(0, loadNanos)
            val ready = CountDownLatch(1)
            val remover = Thread {
                ready.countDown()
                val begun = System.nanoTime()
                while (System.nanoTime() - begun < delay) Thread.onSpinWait()
                manager.removeNotif(target)
            }
            remover.start()
            ready.await()
            storage.release()
            remover.join()

            waitUntil("the load") { manager.notifState.value.notifs.size >= stored - 1 }
            if (manager.notifState.value.notifs.keys != expected) lost++
            scope.cancel()
        }

        assertEquals(0, lost, "removal lost in $lost of $RACE_ITERATIONS runs")
    }

    @Test
    fun `adds and removes from several threads end in the expected state and stored value`() {
        val threads = 6
        val perThread = 200
        val survivingStored = (900_000L..900_020L).toSet()
        val droppedStored = (910_000L..910_005L).toSet()

        repeat(CONTENTION_ITERATIONS) {
            val storage = ThreadSafeStorage(
                storedJson(survivingStored + droppedStored, oneTime = droppedStored),
            )
            val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
            val manager = createManager(storage, scope, BluntHatchet())

            // Thread t adds a, adds b, removes a, for each i. Ids never overlap between threads.
            val kept = (0 until threads).flatMap { t -> (0 until perThread).map { i -> t * 1000L + i * 2 + 1 } }
            val start = CountDownLatch(1)
            val workers = (0 until threads).map { t ->
                Thread {
                    start.await()
                    repeat(perThread) { i ->
                        val a = t * 1000L + i * 2
                        manager.addNotif(notif(a))
                        manager.addNotif(notif(a + 1))
                        manager.removeNotif(a)
                    }
                }.apply { start() }
            }
            start.countDown()
            repeat(Random.nextInt(0, MAX_SPIN)) { Thread.yield() }
            storage.release()
            workers.forEach { it.join() }

            val expected = survivingStored + kept
            waitUntil("the stored value to settle") { idsIn(storage.stored) == expected }
            assertEquals(expected, manager.notifState.value.notifs.keys)
            assertEquals(expected, idsIn(storage.stored))
            scope.cancel()
        }
        assertTrue(true)
    }

    private companion object {
        const val RACE_ITERATIONS = 3000
        const val CONTENTION_ITERATIONS = 30
        const val MAX_SPIN = 300_000
    }
}

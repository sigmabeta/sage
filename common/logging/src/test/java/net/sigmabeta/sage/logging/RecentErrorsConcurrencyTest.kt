package net.sigmabeta.sage.logging

import java.util.concurrent.CountDownLatch
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class RecentErrorsConcurrencyTest {
    @Test
    fun `concurrent writers never lose capacity or corrupt order per writer`() {
        val ring = RecentErrors(capacity = 16)
        val writers = 8
        val perWriter = 500
        val start = CountDownLatch(1)

        val threads = List(writers) { w ->
            thread {
                start.await()
                repeat(perWriter) { n -> ring.add(HatchetError(0L, "w$w", "t", "$n")) }
            }
        }
        start.countDown()
        threads.forEach { it.join() }

        val result = ring.snapshot()
        assertEquals(16, result.size)
        // Within one writer, surviving entries stay in the order that writer added them.
        result.groupBy { it.tag }.values.forEach { own ->
            val numbers = own.map { it.message.toInt() }
            assertEquals(numbers.sorted(), numbers)
        }
    }

    @Test
    fun `no write is lost while the ring has room`() {
        val writers = 8
        val perWriter = 100
        val ring = RecentErrors(capacity = writers * perWriter)
        val start = CountDownLatch(1)

        val threads = List(writers) { w ->
            thread {
                start.await()
                repeat(perWriter) { n -> ring.add(HatchetError(0L, "w$w", "t", "$n")) }
            }
        }
        start.countDown()
        threads.forEach { it.join() }

        assertEquals(writers * perWriter, ring.snapshot().size)
    }

    @Test
    fun `concurrent readers always see a bounded snapshot`() {
        val ring = RecentErrors(capacity = 4)
        val writer = thread { repeat(10_000) { ring.add(HatchetError(0L, "", "", "$it")) } }
        repeat(1_000) { assertTrue(ring.snapshot().size <= 4) }
        writer.join()
    }
}

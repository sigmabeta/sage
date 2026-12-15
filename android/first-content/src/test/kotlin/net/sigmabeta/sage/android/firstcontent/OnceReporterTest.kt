package net.sigmabeta.sage.android.firstcontent

import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class OnceReporterTest {
    @Test
    fun `reports nothing until first content is signalled`() {
        val reports = AtomicInteger()
        OnceReporter { reports.incrementAndGet() }

        assertEquals(0, reports.get())
    }

    @Test
    fun `reports once however often it is invoked`() {
        val reports = AtomicInteger()
        val reporter = OnceReporter { reports.incrementAndGet() }

        repeat(50) { reporter() }

        assertEquals(1, reports.get())
    }

    @Test
    fun `a new reporter for a new activity instance reports again`() {
        val reports = AtomicInteger()

        repeat(3) {
            val reporter = OnceReporter { reports.incrementAndGet() }
            reporter()
            reporter()
        }

        assertEquals(3, reports.get())
    }

    @Test
    fun `reports once when invoked from several threads at the same time`() {
        val reports = AtomicInteger()
        val reporter = OnceReporter { reports.incrementAndGet() }
        val threads = 8
        val start = CountDownLatch(1)
        val pool = Executors.newFixedThreadPool(threads)

        val done = (1..threads).map {
            pool.submit {
                start.await()
                repeat(100) { reporter() }
            }
        }
        start.countDown()
        done.forEach { it.get() }
        pool.shutdown()

        assertEquals(1, reports.get())
    }

    @Test
    fun `a report that throws is not retried`() {
        val attempts = AtomicInteger()
        val reporter = OnceReporter {
            attempts.incrementAndGet()
            error("report failed")
        }

        assertThrows(IllegalStateException::class.java) { reporter() }
        reporter()

        assertEquals(1, attempts.get())
    }
}

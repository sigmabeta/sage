package net.sigmabeta.sage.testing.uitest

import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.Runnable
import java.awt.Toolkit
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import javax.swing.SwingUtilities
import javax.swing.Timer
import kotlin.concurrent.thread
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** What the dispatcher does with a bare block, which `OffThreadResumeTest` cannot show through a scene. */
class UiThreadTestDispatcherTest {
    private val log = CopyOnWriteArrayList<String>()
    private val dispatcher = UiThreadTestDispatcher()

    private fun post(context: CoroutineContext = EmptyCoroutineContext, block: () -> Unit) =
        dispatcher.dispatch(context, Runnable(block))

    @Test
    fun aBlockThatThrowsIsReportedAndLosesNothingBehindIt() {
        val reporter = CoroutineExceptionHandler { _, thrown -> log += "reported ${thrown.message}" }
        SwingUtilities.invokeAndWait {
            Thread {
                post(reporter) { error("first") }
                post { log += "behind" }
            }.apply { start() }.join()
        }
        SwingUtilities.invokeAndWait { }

        assertEquals(listOf("reported first", "behind"), log)
    }

    @Test
    fun aBlockThatRunsUiEventsOfItsOwnLetsTheOthersRun() {
        val ended = CountDownLatch(1)
        post {
            val events = Toolkit.getDefaultToolkit().systemEventQueue.createSecondaryLoop()
            Thread {
                post {
                    log += "second"
                    events.exit()
                }
            }.apply { start() }.join()
            // Keeps a block that never gets its turn from holding the UI thread for good.
            val limit = Timer(LIMIT_MS) { events.exit() }.apply { start() }
            log += "first waits"
            events.enter()
            limit.stop()
            log += "first goes on"
            ended.countDown()
        }
        // Not an event to wait for: the first block would run it.
        assertTrue(ended.await(2L * LIMIT_MS, TimeUnit.MILLISECONDS), "the first block never ended")

        assertEquals(listOf("first waits", "second", "first goes on"), log)
    }

    /** The end of a test waits for the UI thread once, so that has to be enough for all that was posted by then. */
    @Test
    fun aBlockHasRunOnceTheUiThreadGetsToWhatFollowsItsPosting() {
        val late = AtomicInteger()
        List(POSTERS) {
            thread {
                repeat(POSTS) {
                    val ran = AtomicBoolean()
                    post { ran.set(true) }
                    SwingUtilities.invokeAndWait { if (!ran.get()) late.incrementAndGet() }
                }
            }
        }.forEach { it.join() }

        assertEquals(0, late.get(), "blocks left behind")
    }

    @Test
    fun itIsBusyUntilPostedWorkEndsAndOnceMoreAfterIt() {
        assertTrue(dispatcher.isIdleNow)
        SwingUtilities.invokeAndWait {
            Thread {
                post { log += "running, idle: ${dispatcher.isIdleNow}" }
                log += "posted, idle: ${dispatcher.isIdleNow}"
            }.apply { start() }.join()
        }
        SwingUtilities.invokeAndWait { }

        assertEquals(listOf("posted, idle: false", "running, idle: false"), log)
        assertFalse(dispatcher.isIdleNow, "idle before the scene was looked at again")
        assertTrue(dispatcher.isIdleNow)
    }

    private companion object {
        const val LIMIT_MS = 5_000
        const val POSTERS = 4
        const val POSTS = 5_000
    }
}

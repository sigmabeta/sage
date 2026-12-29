package net.sigmabeta.sage.testing.uitest

import androidx.compose.ui.test.IdlingResource
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.InternalCoroutinesApi
import kotlinx.coroutines.Runnable
import kotlinx.coroutines.handleCoroutineException
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import javax.swing.SwingUtilities
import kotlin.coroutines.Continuation
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.coroutines.resume

/**
 * Runs a scene's coroutines on the UI thread, in the order Compose's own unconfined dispatcher runs them.
 *
 * - Resumed on the UI thread: exactly as with Compose's, before the resuming call returns unless another
 *   coroutine is running in place there.
 * - Resumed on another thread, the test's included: in the same way, once the UI thread gets to it.
 *
 * Compose's dispatcher resumes them on whatever thread emitted. An effect then runs there, and so do the layers
 * that it changes, while the UI thread measures or draws, which Compose rejects as multithreaded access.
 *
 * It is also an [IdlingResource], to register with the scene. Compose stops waiting for coroutines while the
 * clock is held, and never knows of those that a resumed one resumes in turn.
 *
 * What is posted before the test ends runs before it ends, and fails it by throwing. A thread that outlives the
 * test can still post after that; nothing waits for it, and what it throws does not fail that test.
 *
 * One per scene. Compose takes its clock from the scene's dispatcher, so it accepts only a [TestDispatcher],
 * whose constructor is internal to kotlinx.coroutines. The README lists all this relies on there.
 */
@OptIn(ExperimentalCoroutinesApi::class, InternalCoroutinesApi::class)
@Suppress("INVISIBLE_MEMBER", "INVISIBLE_REFERENCE") // TestDispatcher's constructor
internal class UiThreadTestDispatcher :
    TestDispatcher(),
    IdlingResource {
    private class Posted(val context: CoroutineContext, val block: Runnable)

    private val unconfined = UnconfinedTestDispatcher()

    // Not one of its own: a test's Main dispatcher, if there is one, has the clock to share.
    override val scheduler get() = unconfined.scheduler

    private val posted = ConcurrentLinkedQueue<Posted>()

    /** Counts the running ones too, which are no longer in [posted]. */
    private val unfinished = AtomicInteger()

    /** Whether posted work has finished that the scene may not have settled since. */
    private val unsettled = AtomicBoolean()

    override fun isDispatchNeeded(context: CoroutineContext): Boolean = !SwingUtilities.isEventDispatchThread()

    override fun dispatch(context: CoroutineContext, block: Runnable) {
        if (SwingUtilities.isEventDispatchThread()) {
            // Only `yield` comes here, which the unconfined dispatcher answers.
            unconfined.dispatch(context, block)
            return
        }
        unfinished.incrementAndGet()
        // One step, so that events come in the order of the blocks: a block has then run once the UI thread gets
        // to anything that follows its posting, such as the end of the test.
        synchronized(posted) {
            posted += Posted(context, block)
            SwingUtilities.invokeLater(::runNextPosted)
        }
    }

    /**
     * Runs the next block in the UI thread's unconfined event loop, so that what it resumes waits for it to
     * suspend, as when it is resumed on that thread. What it resumed has run too when this returns.
     */
    @Suppress("TooGenericExceptionCaught") // whatever it throws is for the test to report, not for the UI thread
    private fun runNextPosted() {
        val next = posted.poll() ?: return
        var ran = false
        val turn = Continuation<Unit>(EmptyCoroutineContext) {
            try {
                next.block.run()
            } catch (thrown: Throwable) {
                handleCoroutineException(next.context, thrown)
            } finally {
                ran = true
            }
        }
        Dispatchers.Unconfined.interceptContinuation(turn).resume(Unit)
        // Still waiting if a coroutine that is running in place runs UI events of its own: runBlocking empties
        // the loop it waits in, which that coroutine may never go back to otherwise.
        while (!ran) runBlocking {}
        unsettled.set(true)
        unfinished.decrementAndGet()
    }

    private fun runPosted() = repeat(posted.size) { runNextPosted() }

    /**
     * Whether no posted work is left. False once after some has finished, because Compose may have looked at the
     * scene before it did, and has to look again.
     */
    override val isIdleNow: Boolean
        get() {
            // Nothing else would run it while this thread waits.
            if (SwingUtilities.isEventDispatchThread()) runPosted()
            return unfinished.get() == 0 && !unsettled.getAndSet(false)
        }

    /**
     * Ends a delay when the clock gets there, frames included, undispatched like Compose's own dispatcher but
     * always on the UI thread. What other threads posted runs first: a frame would run it outside the event loop.
     */
    override fun scheduleResumeAfterDelay(timeMillis: Long, continuation: CancellableContinuation<Unit>) {
        val resume = Runnable {
            onUiThread {
                runPosted()
                unsettled.set(false) // whoever moves the clock looks at the scene again after this
                continuation.run { resumeUndispatched(Unit) }
            }
        }
        val timer = invokeOnTimeout(timeMillis, resume, continuation.context)
        continuation.invokeOnCancellation { timer.dispose() }
    }

    private fun onUiThread(block: () -> Unit) =
        if (SwingUtilities.isEventDispatchThread()) block() else SwingUtilities.invokeAndWait(block)
}

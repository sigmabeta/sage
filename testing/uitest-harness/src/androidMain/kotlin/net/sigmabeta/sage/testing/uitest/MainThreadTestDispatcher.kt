package net.sigmabeta.sage.testing.uitest

import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.InternalCoroutinesApi
import kotlinx.coroutines.Runnable
import kotlinx.coroutines.handleCoroutineException
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlin.coroutines.Continuation
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.coroutines.resume

/**
 * Runs a scene's coroutines on the main thread, in the order the desktop's `UiThreadTestDispatcher` runs them.
 *
 * - Resumed on the main thread while no coroutine is running in place there: at once, before the resuming
 *   call returns.
 * - Resumed by one that is, a ViewModel's on `Dispatchers.Main.immediate` included: after it suspends or
 *   ends, in the order they were resumed.
 * - Resumed on another thread: as either of those, once the main looper gets to it. Waiting for idle waits
 *   for the main looper, so a verb that follows an emission still sees its result.
 *
 * Compose's own unconfined dispatcher resumes them on whatever thread emitted, so an effect runs there, and
 * so can the frame that recomposes. A composition that needs the main thread, such as a navigator's new
 * screen adding a lifecycle observer, then throws.
 *
 * Two things differ from the desktop, because of how Compose wraps the dispatcher on Android:
 *
 * - `yield` always suspends, so whatever started the coroutine in place goes on first. The desktop's goes
 *   straight on when nothing is waiting.
 * - What waited for the same frame resumes as one batch, before anything that those coroutines resume.
 *
 * As on the desktop, an effect that only yields holds back what another thread resumed, which waits in the main
 * looper.
 *
 * Compose takes its clock from the scene's dispatcher, so it accepts only a [TestDispatcher], whose
 * constructor is internal to kotlinx.coroutines. The README lists all this relies on in kotlinx.coroutines,
 * and what to run after updating it.
 */
@OptIn(ExperimentalCoroutinesApi::class, InternalCoroutinesApi::class)
@Suppress("INVISIBLE_MEMBER", "INVISIBLE_REFERENCE") // TestDispatcher's constructor
internal class MainThreadTestDispatcher : TestDispatcher() {
    override val scheduler = TestCoroutineScheduler()

    private val timers = UnconfinedTestDispatcher(scheduler)
    private val mainHandler = Handler(Looper.getMainLooper())

    // Both are used on the main thread only.
    private var waiting = 0
    private var drainPosted = false

    // isDispatchNeeded stays true: Compose asks it once, when a coroutine starts, not at each resume.
    override fun dispatch(context: CoroutineContext, block: Runnable) {
        if (Looper.myLooper() == mainHandler.looper) {
            runInOrder(context, block)
        } else {
            mainHandler.post { runInOrder(context, block) }
        }
    }

    /**
     * Runs [block] in the main thread's unconfined event loop, which is the desktop's: now if the loop is
     * not running, else after what is already in it. A `runBlocking` in a running block runs the loop too.
     */
    @Suppress("TooGenericExceptionCaught") // whatever it throws, what waits behind it still has to run
    private fun runInOrder(context: CoroutineContext, block: Runnable) {
        waiting++
        val turn = Continuation<Unit>(EmptyCoroutineContext) {
            waiting--
            drainLaterIfWaiting()
            try {
                block.run()
            } catch (thrown: Throwable) {
                handleCoroutineException(context, thrown)
            }
        }
        Dispatchers.Unconfined.interceptContinuation(turn).resume(Unit)
        drainLaterIfWaiting()
    }

    /**
     * Has the main looper run what waits, if the running block does not get to it first. It only does so for a
     * block that runs a looper of its own, so each block needs this message pending before it starts as well as
     * after it queues another. One is enough, however many wait.
     */
    private fun drainLaterIfWaiting() {
        if (waiting == 0 || drainPosted) return
        drainPosted = true
        mainHandler.post(::drain)
    }

    private fun drain() {
        drainPosted = false
        while (waiting > 0) runBlocking {}
    }

    /**
     * The scheduler resumes its own dispatcher's delays on the thread that moves the clock, which at the
     * end of a test is not the main thread. Another dispatcher's delays come back through [dispatch].
     */
    override fun scheduleResumeAfterDelay(timeMillis: Long, continuation: CancellableContinuation<Unit>) =
        timers.scheduleResumeAfterDelay(timeMillis, continuation)
}

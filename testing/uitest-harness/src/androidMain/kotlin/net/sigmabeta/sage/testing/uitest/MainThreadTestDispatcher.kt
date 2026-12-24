package net.sigmabeta.sage.testing.uitest

import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.InternalCoroutinesApi
import kotlinx.coroutines.Runnable
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlin.coroutines.CoroutineContext

/**
 * Runs a scene's coroutines on the main thread: at once when they resume there, as
 * [UnconfinedTestDispatcher] does, and through the main looper when they resume on another thread.
 *
 * The unconfined dispatcher resumes them on whatever thread emitted, so an effect runs there, and so
 * can the frame that recomposes. A composition that needs the main thread, such as a navigator's new
 * screen adding a lifecycle observer, then throws. Waiting for idle waits for the main looper, so a
 * verb that follows an emission still sees its result.
 *
 * Compose takes its clock from the scene's dispatcher, so it accepts only a [TestDispatcher], whose
 * constructor is internal to kotlinx.coroutines.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@Suppress("INVISIBLE_MEMBER", "INVISIBLE_REFERENCE") // TestDispatcher's constructor
internal class MainThreadTestDispatcher : TestDispatcher() {
    override val scheduler = TestCoroutineScheduler()

    private val timers = UnconfinedTestDispatcher(scheduler)
    private val mainHandler = Handler(Looper.getMainLooper())

    // isDispatchNeeded stays true: Compose asks it once, when a coroutine starts, not at each resume.
    override fun dispatch(context: CoroutineContext, block: Runnable) {
        if (Looper.myLooper() == mainHandler.looper) block.run() else mainHandler.post(block)
    }

    /**
     * The scheduler resumes its own dispatcher's delays on the thread that moves the clock, which at the
     * end of a test is not the main thread. Another dispatcher's delays come back through [dispatch].
     */
    @InternalCoroutinesApi
    override fun scheduleResumeAfterDelay(timeMillis: Long, continuation: CancellableContinuation<Unit>) =
        timers.scheduleResumeAfterDelay(timeMillis, continuation)
}

package net.sigmabeta.sage.perfbench.device

import android.hardware.display.DisplayManager
import android.os.SystemClock
import android.view.Display
import android.view.InputDevice
import android.view.MotionEvent
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.Configurator

/** The step when the display's refresh rates cannot be read: UiAutomator's own fallback. */
private const val DEFAULT_TOUCH_STEP_MS = 8L

/** Half a second's milliseconds: divided by a refresh rate, two touch events per frame. */
private const val TOUCH_STEP_NUMERATOR = 500f

/**
 * Sends a drag's touch events to the default display, the way UiAutomator's gestures do: one finger,
 * not waiting for the app to handle each event, two events per frame of the fastest refresh rate the
 * display supports. Steps are slept rather than scheduled against a clock, so what a step costs besides
 * the sleep is part of the drag's real speed, and has to match UiAutomator's too (see [send]).
 */
internal class TouchInjector {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    /** Time between two touch events. */
    val stepMs: Long by lazy {
        val fastest = instrumentation.context.getSystemService(DisplayManager::class.java)
            .getDisplay(Display.DEFAULT_DISPLAY)
            ?.supportedRefreshRates
            ?.maxOrNull()
        fastest?.let { (TOUCH_STEP_NUMERATOR / it).toLong() }?.takeIf { it > 0 } ?: DEFAULT_TOUCH_STEP_MS
    }

    fun drag(touches: List<Touch>) {
        val downTime = SystemClock.uptimeMillis()
        performDrag(
            touches,
            inject = { send(it.toMotionEvent(downTime)) },
            pause = { SystemClock.sleep(stepMs) },
        )
    }

    /**
     * Injects [event] without waiting for the app to handle it. UiAutomator reads the service info
     * before every event it injects, a call to the system server: without the same read a drag ran 6
     * to 10% faster on a measured phone, depending on the Scenario, and drew about 3% fewer frames.
     */
    private fun send(event: MotionEvent): Boolean {
        val automation = instrumentation.uiAutomation
        if (automation.serviceInfo == null) logInfo("$BENCH_LABEL stroke: UiAutomation reports no service info")
        return automation.injectInputEvent(event, false)
    }

    private fun Touch.toMotionEvent(downTime: Long): MotionEvent {
        val touch = this
        val pointer = MotionEvent.PointerProperties().apply {
            id = 0
            toolType = Configurator.getInstance().toolType
        }
        val coords = MotionEvent.PointerCoords().apply {
            x = touch.x.toFloat()
            y = touch.y.toFloat()
            pressure = 1f
            size = 1f
        }
        return MotionEvent.obtain(
            downTime,
            SystemClock.uptimeMillis(),
            action.toMotionAction(),
            1,
            arrayOf(pointer),
            arrayOf(coords),
            0,
            0,
            1f,
            1f,
            0,
            0,
            InputDevice.SOURCE_TOUCHSCREEN,
            0,
        )
    }
}

private fun TouchAction.toMotionAction(): Int = when (this) {
    TouchAction.DOWN -> MotionEvent.ACTION_DOWN
    TouchAction.MOVE -> MotionEvent.ACTION_MOVE
    TouchAction.UP -> MotionEvent.ACTION_UP
    TouchAction.CANCEL -> MotionEvent.ACTION_CANCEL
}

package net.sigmabeta.sage.wakelocks

import android.app.Activity
import android.view.WindowManager

/**
 * Keeps the screen on with `FLAG_KEEP_SCREEN_ON` on the window of the app's current Activity.
 *
 * The switch lives as long as the app and an Activity doesn't, so the Activity calls [bindActivity]
 * in `onCreate` and [unbindActivity] in `onDestroy`. An Activity bound while the screen is kept on
 * gets the flag at once. Call every method on the main thread.
 */
class ActivityScreenOnSwitch : ScreenOnSwitch {
    private var activity: Activity? = null
    private var isOn = false

    fun bindActivity(activity: Activity) {
        this.activity = activity
        if (isOn) applyTo(activity)
    }

    /** Forgets [activity], unless another has been bound since. */
    fun unbindActivity(activity: Activity) {
        if (this.activity === activity) this.activity = null
    }

    override fun setScreenOn(on: Boolean) {
        isOn = on
        activity?.let(::applyTo)
    }

    private fun applyTo(activity: Activity) {
        if (isOn) {
            activity.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            activity.window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }
}

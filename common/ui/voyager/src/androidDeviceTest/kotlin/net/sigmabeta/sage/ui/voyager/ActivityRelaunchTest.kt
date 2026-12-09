package net.sigmabeta.sage.ui.voyager

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import cafe.adriel.voyager.core.screen.Screen
import cafe.adriel.voyager.core.screen.ScreenKey
import cafe.adriel.voyager.navigator.Navigator
import org.junit.runner.RunWith
import java.util.concurrent.ConcurrentHashMap
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * The bug the host-scoped store fixes, end to end: an app relaunches its Activity with
 * `FLAG_ACTIVITY_NEW_TASK | FLAG_ACTIVITY_CLEAR_TASK` in the same process. The new Activity shows
 * the same screen (same key) and resolves its view model before the old one is destroyed; the old
 * one's destruction must not clear the new one's view model.
 */
@RunWith(AndroidJUnit4::class)
class ActivityRelaunchTest {
    class TrackedViewModel : ViewModel() {
        @Volatile
        var clearedCount = 0
            private set

        override fun onCleared() {
            clearedCount++
        }
    }

    /** A screen shared by both Activities, as an app's `data object` screens are. */
    private object Home : Screen {
        override val key: ScreenKey = "relaunch-home"

        @Composable
        override fun Content() = WithPerScreenViewModelStore(this) {
            val viewModel = viewModel { TrackedViewModel() }
            val activity = LocalContext.current.findActivity()
            SideEffect { seen.putIfAbsent(activity, viewModel) }
        }
    }

    @Test
    fun theOldActivitysDestructionLeavesTheRelaunchedActivitysViewModel() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val application = context.applicationContext as Application
        var first: Activity? = null
        var resolvedBeforeOldWentAway: TrackedViewModel? = null
        val callbacks = object : Application.ActivityLifecycleCallbacks {
            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {
                (activity as? ComponentActivity)?.setContent { Navigator(Home) }
            }

            override fun onActivityDestroyed(activity: Activity) {
                if (activity === first) {
                    resolvedBeforeOldWentAway = seen.entries.firstOrNull { it.key !== first }?.value
                }
            }

            override fun onActivityStarted(activity: Activity) = Unit
            override fun onActivityResumed(activity: Activity) = Unit
            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivityStopped(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
        }
        application.registerActivityLifecycleCallbacks(callbacks)
        var second: Activity? = null
        try {
            val launch = Intent(context, ComponentActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            val old = instrumentation.startActivitySync(launch)
            first = old
            waitUntil("the first Activity shows the screen") { seen[old] != null }
            val oldViewModel = seen.getValue(old)

            val relaunch = Intent(context, ComponentActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            val new = instrumentation.startActivitySync(relaunch)
            second = new
            waitUntil("the old Activity is destroyed") { old.isDestroyed }
            instrumentation.waitForIdleSync()

            val newViewModel = assertNotNull(seen[new], "the relaunched Activity shows the screen")
            assertNotNull(
                resolvedBeforeOldWentAway,
                "precondition: the new Activity resolved its view model before the old one was destroyed",
            )
            assertEquals(1, oldViewModel.clearedCount, "the old Activity's view model is cleared once")
            assertEquals(0, newViewModel.clearedCount, "the relaunched Activity's view model survives")
            assertTrue(!new.isFinishing)
        } finally {
            instrumentation.runOnMainSync { second?.finish() }
            application.unregisterActivityLifecycleCallbacks(callbacks)
            seen.clear()
        }
    }

    private fun waitUntil(what: String, condition: () -> Boolean) {
        val deadline = SystemClock.uptimeMillis() + TIMEOUT_MS
        while (SystemClock.uptimeMillis() < deadline) {
            var met = false
            InstrumentationRegistry.getInstrumentation().runOnMainSync { met = condition() }
            if (met) return
            SystemClock.sleep(POLL_MS)
        }
        error("timed out waiting until $what")
    }

    private companion object {
        const val TIMEOUT_MS = 15_000L
        const val POLL_MS = 50L

        /** The view model each Activity's screen resolved first. */
        val seen = ConcurrentHashMap<Activity, TrackedViewModel>()
    }
}

private tailrec fun Context.findActivity(): Activity = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> error("not hosted by an Activity")
}

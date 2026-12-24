package net.sigmabeta.sage.ui.tabshell

import android.app.Activity
import android.app.Application
import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import cafe.adriel.voyager.core.screen.Screen
import cafe.adriel.voyager.core.screen.ScreenKey
import net.sigmabeta.sage.list.WidthClass
import net.sigmabeta.sage.ui.navscaffold.ShellNavItem
import org.junit.After
import org.junit.Before
import org.junit.runner.RunWith
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotSame
import kotlin.test.assertNull

/**
 * The shell in a real Activity that is recreated, as for a configuration change it does not handle. The
 * other specs also run on a device, in an Activity of the Compose test's own, but cannot recreate it.
 */
@RunWith(AndroidJUnit4::class)
class SageTabShellActivityTest {
    class TrackedViewModel : ViewModel() {
        var clearedCount = 0
            private set

        override fun onCleared() {
            clearedCount++
        }
    }

    /** Saved with the Activity, so it holds nothing but its key. */
    private data class TrackedScreen(override val key: ScreenKey) : Screen {
        @Composable
        override fun Content() {
            val viewModel = viewModel { TrackedViewModel() }
            var count by rememberSaveable { mutableIntStateOf(0) }
            SideEffect {
                made.getOrPut(key) { mutableSetOf() } += viewModel
                counts[key] = count
                increments[key] = { count++ }
            }
            Text("$key: $count")
        }
    }

    private class TestTab(key: String) :
        ShellTab(
            navItem = ShellNavItem(key = key, label = key, icon = { Box(Modifier.size(24.dp)) }),
            root = TrackedScreen(key),
        )

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val application = instrumentation.targetContext.applicationContext as Application
    private var activity: Activity? = null
    private var navigator: ShellNavigator? = null

    /** Runs once, as the relaunch pauses the old Activity: before it saves its state and is destroyed. */
    private var duringRelaunch: (() -> Unit)? = null

    private val callbacks = object : Application.ActivityLifecycleCallbacks {
        override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {
            this@SageTabShellActivityTest.activity = activity
            navigator = null
            (activity as? ComponentActivity)?.setContent { MaterialTheme { Shell() } }
        }

        override fun onActivityStarted(activity: Activity) = Unit
        override fun onActivityResumed(activity: Activity) = Unit
        override fun onActivityPaused(activity: Activity) {
            if (activity.isChangingConfigurations) duringRelaunch.also { duringRelaunch = null }?.invoke()
        }

        override fun onActivityStopped(activity: Activity) = Unit
        override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
        override fun onActivityDestroyed(activity: Activity) = Unit
    }

    @Composable
    private fun Shell() {
        val topBar = ShellTopBarOptions(
            menuDescription = "Menu",
            backDescription = "Back",
            onMenu = null,
            actions = {
                val current = LocalShellNavigator.current
                SideEffect { navigator = current }
            },
        )
        SageTabShell(tabs = tabs, widthClass = WidthClass.COMPACT, topBar = topBar)
    }

    @Before
    fun launch() {
        listOf(made, counts, increments).forEach { it.clear() }
        application.registerActivityLifecycleCallbacks(callbacks)
        instrumentation.startActivitySync(
            Intent(instrumentation.targetContext, ComponentActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
        waitUntil("the shell shows its home tab") { navigator != null && HOME in made }
    }

    @After
    fun finish() {
        instrumentation.runOnMainSync { activity?.finish() }
        application.unregisterActivityLifecycleCallbacks(callbacks)
    }

    @Test
    fun aRecreatedActivityKeepsItsScreensStateAndViewModels() {
        openDetailOnOther()
        onMain { increments.getValue(DETAIL)() }
        waitUntil("the detail counts") { counts[DETAIL] == 1 }

        recreate()
        waitUntil("the detail is restored") { counts[DETAIL] == 1 }
        onMain { listOf(HOME, OTHER, DETAIL).forEach { assertEquals(listOf(0), cleared(it), it) } }

        onMain { navigator!!.back() }
        waitUntil("the popped detail is cleared") { cleared(DETAIL) == listOf(1) }
        onMain { navigator!!.selectTab(HOME) }
        instrumentation.waitForIdleSync()
        onMain { listOf(HOME, OTHER).forEach { assertEquals(listOf(0), cleared(it), it) } }
    }

    @Test
    fun aScreenPoppedJustBeforeTheActivityIsRecreatedIsCleared() {
        openDetailOnOther()
        // Android pauses, saves, destroys and relaunches in one main-thread message, so no frame can compose
        // the pop before the old Activity is gone.
        duringRelaunch = { navigator!!.back() }
        recreate()
        waitUntil("the popped detail is cleared") { cleared(DETAIL) == listOf(1) }
        onMain { listOf(HOME, OTHER).forEach { assertEquals(listOf(0), cleared(it), it) } }
    }

    private fun openDetailOnOther() {
        onMain { navigator!!.selectTab(OTHER) }
        waitUntil("the other tab shows") { OTHER in made }
        onMain { navigator!!.push(TrackedScreen(DETAIL)) }
        waitUntil("the detail shows") { DETAIL in made }
    }

    /** Recreates the Activity and waits for the new shell. */
    private fun recreate() {
        val old = activity
        onMain {
            counts.clear()
            old!!.recreate()
        }
        waitUntil("the new Activity shows the shell") { activity !== old && navigator != null }
        onMain {
            assertNotSame(old, activity)
            assertNull(duringRelaunch, "the relaunch paused the old Activity")
        }
    }

    private fun cleared(key: String) = made.getValue(key).map { it.clearedCount }

    /** Runs [block] on the main thread and rethrows here what it throws, which would end the process there. */
    private fun onMain(block: () -> Unit) {
        var result = Result.success(Unit)
        instrumentation.runOnMainSync { result = runCatching(block) }
        result.getOrThrow()
    }

    private fun waitUntil(what: String, condition: () -> Boolean) {
        val deadline = SystemClock.uptimeMillis() + TIMEOUT_MS
        while (SystemClock.uptimeMillis() < deadline) {
            var met = false
            onMain { met = condition() }
            if (met) return
            SystemClock.sleep(POLL_MS)
        }
        error("timed out waiting until $what")
    }

    private companion object {
        const val HOME = "home"
        const val OTHER = "other"
        const val DETAIL = "detail"
        const val TIMEOUT_MS = 15_000L
        const val POLL_MS = 50L

        val tabs = listOf(HOME, OTHER).map(::TestTab)

        /** By screen key, across Activity instances: view models, saved counters and how to raise them. */
        val made = mutableMapOf<String, MutableSet<TrackedViewModel>>()
        val counts = mutableMapOf<String, Int>()
        val increments = mutableMapOf<String, () -> Unit>()
    }
}

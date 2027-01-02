package net.sigmabeta.sage.ui.viewer

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.LocalLifecycleOwner
import cafe.adriel.voyager.core.screen.Screen
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.flowOf
import net.sigmabeta.sage.appcomm.ActionSink
import net.sigmabeta.sage.appcomm.EventSink
import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.appcomm.SageEvent
import net.sigmabeta.sage.coroutines.SageDispatchers
import net.sigmabeta.sage.ui.list.currentWindowWidthClass
import net.sigmabeta.sage.ui.navscaffold.ShellNavItem
import net.sigmabeta.sage.ui.pagestrip.rememberPageStripState
import net.sigmabeta.sage.ui.tabshell.LocalShellNavigator
import net.sigmabeta.sage.ui.tabshell.SageTabShell
import net.sigmabeta.sage.ui.tabshell.ShellNavigator
import net.sigmabeta.sage.ui.tabshell.ShellTab
import net.sigmabeta.sage.ui.tabshell.ShellTopBarOptions
import net.sigmabeta.sage.ui.voyager.LocalScreenLifecycleOwner
import net.sigmabeta.sage.ui.voyager.ScreenLifecycleEffect
import net.sigmabeta.sage.wakelocks.WakeLockManager

/** An app with the real tab shell and viewer, in real time, for what the system does to its window. */
class ViewerShellActivity : ComponentActivity() {
    internal lateinit var navigator: ShellNavigator
        private set
    internal var isDialogShown by mutableStateOf(false)

    /** What the system's bars cover, as the app is laid out with it: it slides along with them. */
    internal var systemBars = WindowInsets()
        private set
    private val bus = TestBus()
    private val bars = UiChromeVisibility(bus).also(bus::addEventSink)
    private val viewers = mutableMapOf<String, ShellViewer>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MaterialTheme {
                CompositionLocalProvider(LocalScreenLifecycleOwner provides LocalLifecycleOwner.current) {
                    Shell()
                }
                if (isDialogShown) Dialog(onDismissRequest = { isDialogShown = false }) { Text("Dialog") }
            }
        }
    }

    @Composable
    private fun Shell() {
        val insets = WindowInsets.systemBars
        SideEffect { systemBars = insets }
        val topBar = ShellTopBarOptions(
            menuDescription = "Menu",
            backDescription = "Back",
            onMenu = null,
            actions = {
                val current = LocalShellNavigator.current
                SideEffect { navigator = current }
            },
        )
        SageTabShell(
            tabs = remember { listOf(HOME, OTHER).map(::PlainTab) },
            widthClass = currentWindowWidthClass(),
            topBar = topBar,
            onRouteChanged = { bus.sendEvent(SageEvent.NavigateSuccessTo(it.screen?.key ?: it.tabKey)) },
        )
    }

    internal fun openViewer(key: String) = navigator.push(ViewerScreen(key))

    internal fun openPlain(key: String) = navigator.push(PlainScreen(key))

    @Composable
    internal fun ViewerContent(route: String) {
        val viewer = remember { viewers.getOrPut(route) { ShellViewer(route, bus) } }
        ScreenLifecycleEffect(viewer)
        val barsVisible by bars.visible.collectAsState()
        ViewerChrome(visible = barsVisible)
        ViewerSurface(viewer) {
            val controls by viewer.controls.state.collectAsState()
            ViewerPageStrip(
                state = rememberPageStripState(0, onFocusedPageChange = {}),
                decoder = remember { GreyPages(PAGES) },
                controls = controls,
                actionSink = viewer,
            )
        }
    }

    internal companion object {
        const val HOME = "home"
        const val OTHER = "other"
    }
}

/** What an app's view model does for a viewer, as the README says. */
private class ShellViewer(route: String, private val bus: TestBus) :
    ActionSink,
    EventSink {
    val controls = ViewerControls(
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
        dispatchers = SageDispatchers(Dispatchers.Main, Dispatchers.Main, Dispatchers.Default, Dispatchers.Default),
        wakeLockManager = NoLock,
        keepScreenOn = flowOf(false),
        sendEvent = bus.sendEvent,
        ownsRoute = { it == route },
    )

    override fun sendEvent(event: SageEvent) = controls.handleEvent(event)

    override fun sendAction(action: SageAction) {
        when (action) {
            SageAction.Resume -> bus.addEventSink(this)
            SageAction.Pause -> bus.removeEventSink(this)
            else -> Unit
        }
        controls.handleAction(action)
    }
}

private object NoLock : WakeLockManager {
    override fun keepScreenOn(owner: Any) = Unit
    override fun allowScreenOff(owner: Any) = Unit
}

/** Saved with the Activity, as every screen is, so it holds nothing but its key. */
private class ViewerScreen(override val key: String) : Screen {
    @Composable
    override fun Content() = (LocalActivity.current as ViewerShellActivity).ViewerContent(key)
}

private class PlainScreen(override val key: String) : Screen {
    @Composable
    override fun Content() = Box(Modifier.fillMaxSize()) { Text(key) }
}

private class PlainTab(key: String) :
    ShellTab(
        navItem = ShellNavItem(key = key, label = key, icon = { Box(Modifier.size(24.dp)) }),
        root = PlainScreen("$key-root"),
    )

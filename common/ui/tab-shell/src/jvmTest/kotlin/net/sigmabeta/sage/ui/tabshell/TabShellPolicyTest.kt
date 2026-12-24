package net.sigmabeta.sage.ui.tabshell

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.SaveableStateHolder
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.SaverScope
import cafe.adriel.voyager.core.annotation.ExperimentalVoyagerApi
import cafe.adriel.voyager.core.annotation.InternalVoyagerApi
import cafe.adriel.voyager.core.screen.Screen
import cafe.adriel.voyager.navigator.Navigator
import cafe.adriel.voyager.navigator.NavigatorDisposeBehavior
import net.sigmabeta.sage.components.TitleBarModel
import net.sigmabeta.sage.ui.navscaffold.ShellChrome
import net.sigmabeta.sage.ui.navscaffold.ShellNavItem
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class TabShellPolicyTest {
    private class ScreenStub(override val key: String) : Screen {
        @Composable
        override fun Content() = Unit
    }

    private open class FakeTab(
        key: String,
        root: Screen,
    ) : ShellTab(
        navItem = ShellNavItem(key = key, label = key, icon = {}),
        root = root,
    )

    private object NoStateHolder : SaveableStateHolder {
        @Composable
        override fun SaveableStateProvider(key: Any, content: @Composable () -> Unit) = content()

        override fun removeState(key: Any) = Unit
    }

    @OptIn(InternalVoyagerApi::class)
    private fun stubNavigator(root: Screen): Navigator =
        Navigator(listOf(root), root.key, NoStateHolder, NavigatorDisposeBehavior(true, true))

    @OptIn(InternalVoyagerApi::class)
    private fun stubTabNavigator(vararg tabs: ShellTab): Navigator =
        Navigator(tabs.toList(), "tabs", NoStateHolder, NavigatorDisposeBehavior(true, true))

    @OptIn(ExperimentalVoyagerApi::class, InternalVoyagerApi::class)
    private fun tabKeysSaver(
        tabs: State<List<ShellTab>>,
        initialScreens: List<Screen>,
    ): Saver<Navigator, Any> =
        shellTabKeysNavigatorSaver(tabs).saver(
            initialScreens = initialScreens,
            key = "tabs",
            stateHolder = NoStateHolder,
            disposeBehavior = NavigatorDisposeBehavior(true, true),
            parent = null,
        )

    private val saveAnything = object : SaverScope {
        override fun canBeSaved(value: Any): Boolean = true
    }

    private val homeRoot = ScreenStub("home-root")
    private val browseRoot = ScreenStub("browse-root")
    private val detail = ScreenStub("detail")
    private val tabless = object : Screen, TablessScreen {
        override val key: String = "tabless"

        @Composable
        override fun Content() = Unit
    }
    private val homeTab = FakeTab("home", homeRoot)
    private val browseTab = FakeTab("browse", browseRoot)

    @Test
    fun `a tabless screen selects no nav item`() {
        assertNull(selectedNavKey("home", tabless))
        assertEquals("home", selectedNavKey("home", homeRoot))
        assertEquals("browse", selectedNavKey("browse", detail))
    }

    @Test
    fun `re-tapping the selected tab pops to root while selecting another tab switches`() {
        assertEquals(TabTap.PopToRoot, tabTapFor("home", "home"))
        assertEquals(TabTap.SwitchTab, tabTapFor("home", "browse"))
    }

    @Test
    fun `the active screen falls back to the current tab root during registration lag`() {
        assertEquals(detail, activeScreenFor(currentTabRoot = browseRoot, registeredScreen = detail))
        assertEquals(browseRoot, activeScreenFor(currentTabRoot = browseRoot, registeredScreen = null))
    }

    @Test
    fun `the navigator registry keeps one entry per tab and ignores a stale unregister`() {
        val registry = ShellActiveTabNavigator()
        val home = stubNavigator(homeRoot)
        val browse = stubNavigator(browseRoot)
        val homeAgain = stubNavigator(homeRoot)

        registry.register("home", home)
        registry.register("browse", browse)
        assertSame(home, registry.navigatorFor("home"))
        assertSame(browse, registry.navigatorFor("browse"))

        // Browse leaving composition does not touch home's registration.
        registry.unregister("browse", browse)
        assertSame(home, registry.navigatorFor("home"))
        assertNull(registry.navigatorFor("browse"))

        // A stale dispose of an older home navigator leaves the newer one registered.
        registry.register("home", homeAgain)
        registry.unregister("home", home)
        assertSame(homeAgain, registry.navigatorFor("home"))
    }

    @OptIn(ExperimentalVoyagerApi::class, InternalVoyagerApi::class)
    @Test
    fun `restoring a tab at its root removes the saved state of the screens it drops, for that tab only`() {
        class RecordingStateHolder : SaveableStateHolder {
            val removed = mutableListOf<Any>()

            @Composable
            override fun SaveableStateProvider(key: Any, content: @Composable () -> Unit) = content()

            override fun removeState(key: Any) {
                removed += key
            }
        }
        val stateHolder = RecordingStateHolder()
        val screenStates = RecordingStateHolder()
        val activeTabNavigator = ShellActiveTabNavigator()
        val saver = shellTabNavigatorSaver(activeTabNavigator, "home", screenStates).saver(
            initialScreens = listOf(homeRoot),
            key = "home",
            stateHolder = stateHolder,
            disposeBehavior = NavigatorDisposeBehavior(true, true),
            parent = null,
        )
        val saved = listOf(homeRoot, detail, tabless)

        assertEquals(saved, saver.restore(saved)!!.items)
        assertEquals(emptyList(), stateHolder.removed + screenStates.removed)

        activeTabNavigator.resetToRootOnNextEntry("home")
        assertEquals(listOf<Screen>(homeRoot), saver.restore(saved)!!.items)
        assertEquals(listOf<Any>("detail", "tabless"), screenStates.removed)
        // The second key of each pair is the one Voyager's Android lifecycle owner saves under.
        assertEquals(
            listOf<Any>(
                "detail:transition:home",
                "detail:transition:home:lifecycle",
                "tabless:transition:home",
                "tabless:transition:home:lifecycle",
            ),
            stateHolder.removed,
        )
    }

    @Test
    fun `a route at a tab root has no top screen and routes compare by tab and screen`() {
        val rootRoute = shellRouteFor(homeTab, homeRoot)
        assertEquals(ShellTarget("home"), rootRoute)
        assertEquals(rootRoute, shellRouteFor(homeTab, homeRoot))
        assertEquals(ShellTarget("home", detail), shellRouteFor(homeTab, detail))
        assertNotEquals(rootRoute, shellRouteFor(homeTab, detail))
        assertNotEquals(shellRouteFor(homeTab, detail), shellRouteFor(browseTab, detail))
        assertEquals("home/detail", shellRouteKey("home", detail.key))
    }

    @Test
    fun `ShellTarget backStack defaults empty and route reports never carry it`() {
        val parent = ScreenStub("parent")
        val plain = ShellTarget("home", detail)
        assertEquals(emptyList(), plain.backStack)
        assertEquals(ShellTarget("home", detail, backStack = emptyList()), plain)
        assertNotEquals(ShellTarget("home", detail, backStack = listOf(parent)), plain)
        assertEquals(
            ShellTarget("home", detail, backStack = listOf(parent)),
            plain.copy(backStack = listOf(parent)),
        )
        // A route report names only the tab and top screen, always with an empty back stack.
        val route = shellRouteFor(homeTab, detail)
        assertEquals(emptyList(), route.backStack)
        assertEquals(ShellTarget("home", detail), route)
    }

    @Test
    fun `the reset-on-entry set survives saving and restoring`() {
        val navigator = ShellActiveTabNavigator()
        navigator.resetToRootOnNextEntry("home")
        navigator.resetToRootOnNextEntry("browse")
        navigator.clearRootReset("browse")

        val saver = ShellActiveTabNavigator.Saver
        val scope = object : SaverScope {
            override fun canBeSaved(value: Any): Boolean = true
        }
        val saved = with(saver) { scope.save(navigator) }
        val restored = requireNotNull(saver.restore(requireNotNull(saved)))

        assertTrue(restored.rootResetPending("home"))
        assertFalse(restored.rootResetPending("browse"))
    }

    @Test
    fun `effective chrome is the active screen request, else its declared chrome, else the default`() {
        val homeA = ShellRequestKey("home", "a")
        val homeB = ShellRequestKey("home", "b")
        val homeC = ShellRequestKey("home", "c")
        val hiddenTop = ShellChrome(showTopBar = false)
        val hiddenNav = ShellChrome(showNavBar = false)
        val requests = mapOf(homeA to hiddenTop, homeB to hiddenNav)
        val fallback = ShellChrome(showBottomOverlay = false)

        assertEquals(hiddenTop, effectiveShellChrome(requests, homeA, null, ShellChrome.Default))
        assertEquals(hiddenNav, effectiveShellChrome(requests, homeB, hiddenTop, ShellChrome.Default))
        assertEquals(hiddenTop, effectiveShellChrome(requests, homeC, hiddenTop, fallback))
        assertEquals(fallback, effectiveShellChrome(requests, homeC, null, fallback))
        // Another tab's request under the same screen key does not apply.
        assertEquals(fallback, effectiveShellChrome(requests, ShellRequestKey("browse", "a"), null, fallback))
    }

    @Test
    fun `effective title is the active screen report, else its declared title, else null`() {
        val homeA = ShellRequestKey("home", "a")
        val homeB = ShellRequestKey("home", "b")
        val reported = TitleBarModel(title = "Reported", subtitle = "Sub")
        val declared = TitleBarModel(title = "Declared")
        val reports = mapOf(homeA to reported)

        assertEquals(reported, effectiveShellTitle(reports, homeA, declared))
        assertEquals(declared, effectiveShellTitle(reports, homeB, declared))
        assertNull(effectiveShellTitle(reports, homeB, null))
        assertNull(effectiveShellTitle(reports, ShellRequestKey("browse", "a"), null))
    }

    @Test
    fun `top bar title uses the reported title and falls back to the tab label`() {
        assertEquals("Reported", shellTopBarTitle(TitleBarModel(title = "Reported"), "Home"))
        assertEquals("Home", shellTopBarTitle(TitleBarModel(title = null), "Home"))
        assertEquals("Home", shellTopBarTitle(null, "Home"))
    }

    @Test
    fun `top bar leading prefers back then menu then none`() {
        val showBack = TitleBarModel(title = "Screen")
        val hideBack = TitleBarModel(title = "Screen", shouldShowBack = false)

        assertEquals(
            ShellTopBarLeadingChoice.Back,
            topBarLeadingFor(reported = null, canPop = true, hasMenu = true),
        )
        assertEquals(
            ShellTopBarLeadingChoice.Menu,
            topBarLeadingFor(reported = null, canPop = false, hasMenu = true),
        )
        assertEquals(
            ShellTopBarLeadingChoice.None,
            topBarLeadingFor(reported = null, canPop = false, hasMenu = false),
        )
        assertEquals(
            ShellTopBarLeadingChoice.Back,
            topBarLeadingFor(reported = showBack, canPop = false, hasMenu = false),
        )
        assertEquals(
            ShellTopBarLeadingChoice.Menu,
            topBarLeadingFor(reported = hideBack, canPop = true, hasMenu = true),
        )
        assertEquals(
            ShellTopBarLeadingChoice.None,
            topBarLeadingFor(reported = hideBack, canPop = true, hasMenu = false),
        )
    }

    @Test
    fun `the replace flag is marked by an in-app Back and consumed once by the route report`() {
        val replace = ReplaceNextReport()
        assertFalse(replace.consume())

        replace.mark()
        assertTrue(replace.consume())
        assertFalse(replace.consume())

        replace.mark()
        replace.mark()
        assertTrue(replace.consume())
        assertFalse(replace.consume())
    }

    @Test
    fun `platform Back is enabled only at a non-home tab root`() {
        assertFalse(shellPlatformBackEnabled(canPop = true, currentTabKey = "home", homeTabKey = "home"))
        assertFalse(shellPlatformBackEnabled(canPop = true, currentTabKey = "browse", homeTabKey = "home"))
        assertTrue(shellPlatformBackEnabled(canPop = false, currentTabKey = "browse", homeTabKey = "home"))
        assertFalse(shellPlatformBackEnabled(canPop = false, currentTabKey = "home", homeTabKey = "home"))
    }

    @Test
    fun `the tab navigator saves only tab keys and restores the current tab instances`() {
        val tabs = mutableStateOf(listOf(homeTab, browseTab))
        val saver = tabKeysSaver(tabs, initialScreens = listOf(homeTab))
        val saved = requireNotNull(
            with(saver) { saveAnything.save(stubTabNavigator(homeTab, browseTab)) },
        )

        assertEquals(listOf("home", "browse"), saved)
        assertTrue((saved as List<*>).all { it is String })

        val restored = requireNotNull(saver.restore(saved))
        assertEquals(listOf("home", "browse"), restored.items.map { it.key })
        assertSame(homeTab, restored.items[0])
        assertSame(browseTab, restored.items[1])
    }

    @Test
    fun `restoring resolves keys against the latest tabs and falls back to the initial screens`() {
        val tabs = mutableStateOf(listOf(homeTab, browseTab))
        val saver = tabKeysSaver(tabs, initialScreens = listOf(homeTab))
        val goneTab = FakeTab("gone", ScreenStub("gone-root"))
        val saved = requireNotNull(
            with(saver) { saveAnything.save(stubTabNavigator(goneTab, browseTab)) },
        )
        assertEquals(listOf("gone", "browse"), saved)

        // A removed tab key is dropped; the remaining key resolves to the live tab instance.
        val liveBrowse = FakeTab("browse", browseRoot)
        tabs.value = listOf(homeTab, liveBrowse)
        val restored = requireNotNull(saver.restore(saved))
        assertEquals(listOf(liveBrowse), restored.items)
        assertSame(liveBrowse, restored.lastItem)

        // No saved key matching the current tabs falls back to the initial screens.
        tabs.value = listOf(FakeTab("profile", ScreenStub("profile-root")))
        val fallback = requireNotNull(saver.restore(saved))
        assertSame(homeTab, fallback.lastItem)
    }

    @Test
    fun `the back policy table covers every pop and tab-root case`() {
        assertEquals(
            ShellBackAction.Pop,
            shellBackActionFor(canPop = true, currentTabKey = "home", homeTabKey = "home"),
        )
        assertEquals(
            ShellBackAction.Pop,
            shellBackActionFor(canPop = true, currentTabKey = "browse", homeTabKey = "home"),
        )
        assertEquals(
            ShellBackAction.SelectHome,
            shellBackActionFor(canPop = false, currentTabKey = "browse", homeTabKey = "home"),
        )
        assertEquals(
            ShellBackAction.Outer,
            shellBackActionFor(canPop = false, currentTabKey = "home", homeTabKey = "home"),
        )
    }
}

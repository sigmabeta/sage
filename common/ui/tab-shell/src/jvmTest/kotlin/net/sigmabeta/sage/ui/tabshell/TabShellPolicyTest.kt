package net.sigmabeta.sage.ui.tabshell

import androidx.compose.runtime.Composable
import androidx.compose.runtime.saveable.SaverScope
import cafe.adriel.voyager.core.screen.Screen
import net.sigmabeta.sage.components.TitleBarModel
import net.sigmabeta.sage.ui.navscaffold.ShellChrome
import net.sigmabeta.sage.ui.navscaffold.ShellNavItem
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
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
        key = key,
        navItem = ShellNavItem(key = key, label = key, icon = {}),
        root = root,
    )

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
        assertEquals(
            browseRoot,
            activeScreenFor(
                currentTabKey = "browse",
                currentTabRoot = browseRoot,
                registeredTabKey = "home",
                registeredScreen = detail,
            ),
        )
        assertEquals(
            browseRoot,
            activeScreenFor(
                currentTabKey = "browse",
                currentTabRoot = browseRoot,
                registeredTabKey = null,
                registeredScreen = detail,
            ),
        )
        assertEquals(
            detail,
            activeScreenFor(
                currentTabKey = "browse",
                currentTabRoot = browseRoot,
                registeredTabKey = "browse",
                registeredScreen = detail,
            ),
        )
        assertEquals(
            browseRoot,
            activeScreenFor(
                currentTabKey = "browse",
                currentTabRoot = browseRoot,
                registeredTabKey = "browse",
                registeredScreen = null,
            ),
        )
    }

    @Test
    fun `a route at a tab root has no top screen and routes compare by tab and screen`() {
        val rootRoute = shellRouteFor(homeTab, homeRoot)
        assertEquals(ShellRoute("home", null), rootRoute)
        assertEquals(rootRoute, shellRouteFor(homeTab, homeRoot))
        assertEquals(ShellRoute("home", detail), shellRouteFor(homeTab, detail))
        assertNotEquals(rootRoute, shellRouteFor(homeTab, detail))
        assertNotEquals(shellRouteFor(homeTab, detail), shellRouteFor(browseTab, detail))
        assertEquals("home/detail", shellRouteKey("home", detail.key))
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

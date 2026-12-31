package net.sigmabeta.sage.ui.tabshell

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import cafe.adriel.voyager.core.screen.Screen
import net.sigmabeta.sage.list.WidthClass
import net.sigmabeta.sage.ui.navscaffold.ShellNavItem
import net.sigmabeta.sage.webshell.BrowserHistoryBridge
import net.sigmabeta.sage.webshell.BrowserNavigation
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

private object BrowserARoot : Screen {
    override val key: String = "a-root"

    @Composable
    override fun Content() {
        Text("A root", Modifier.testTag("screen-a-root"))
    }
}

private object BrowserBRoot : Screen {
    override val key: String = "b-root"

    @Composable
    override fun Content() {
        Text("B root", Modifier.testTag("screen-b-root"))
    }
}

private object BrowserCRoot : Screen {
    override val key: String = "c-root"

    @Composable
    override fun Content() {
        Text("C root", Modifier.testTag("screen-c-root"))
    }
}

private object BrowserDeep : Screen {
    override val key: String = "deep"

    @Composable
    override fun Content() {
        Text("B deep", Modifier.testTag("screen-b-deep"))
    }
}

private object BrowserStackParent : Screen {
    override val key: String = "stack-parent"

    @Composable
    override fun Content() {
        Text("B parent", Modifier.testTag("screen-b-parent"))
    }
}

/**
 * Not an object: decoding a URL builds a fresh instance, like an app's codec would. A data class,
 * so the decoded copy equals the one on the stack.
 */
private data class BrowserStackChild(val id: String = "only") : Screen {
    override val key: String get() = if (id == "only") "stack-child" else "stack-child/$id"

    @Composable
    override fun Content() {
        Text("B child", Modifier.testTag("screen-b-child"))
    }
}

/**
 * Not an object: decoding a URL builds a fresh instance, like an app's codec would. A data class,
 * so the decoded copy equals the one on the stack. Its key includes its arguments per the
 * standards.
 */
private data class BrowserDetail(val id: String = "only") : Screen {
    override val key: String get() = "detail/$id"

    @Composable
    override fun Content() {
        Text("B detail", Modifier.testTag("screen-b-detail"))
    }
}

/** A screen with no URL: [encodeTarget] returns null for it. */
private object BrowserUnrouted : Screen {
    override val key: String = "unrouted"

    @Composable
    override fun Content() {
        Text("Unrouted", Modifier.testTag("screen-unrouted"))
    }
}

private class BrowserTab(key: String, label: String, root: Screen) :
    ShellTab(
        navItem = ShellNavItem(
            key = key,
            label = label,
            icon = { Box(Modifier.size(24.dp)) },
        ),
        root = root,
    )

private val browserTabs = listOf(
    BrowserTab("a", "Tab A", BrowserARoot),
    BrowserTab("b", "Tab B", BrowserBRoot),
    BrowserTab("c", "Tab C", BrowserCRoot),
)

private val browserScreens: Map<String, () -> Screen> = mapOf(
    BrowserDeep.key to { BrowserDeep },
    BrowserStackParent.key to { BrowserStackParent },
    BrowserStackChild().key to { BrowserStackChild() },
    "detail" to { BrowserDetail() },
)

/**
 * `/tab` and `/tab/screen`; ignores a query and trailing slash so canonical rewrites are visible.
 * `BrowserDetail` keeps the compact `/detail` route and puts a non-default id after it.
 */
private fun encodeTarget(target: ShellTarget): String? {
    if (target.screen == BrowserUnrouted) return null
    val screenRoute = when (val screen = target.screen) {
        null -> null
        is BrowserDetail -> if (screen.id == "only") "detail" else "detail/${screen.id}"
        else -> screen.key
    }
    return if (screenRoute == null) "/${target.tabKey}" else "/${target.tabKey}/$screenRoute"
}

private fun decodeUrl(location: String): ShellTarget? {
    val path = location.substringBefore('?').trimEnd('/')
    val parts = path.split('/').filter { it.isNotEmpty() }
    val tabKey = parts.firstOrNull()?.takeIf { key -> browserTabs.any { it.key == key } }
    return when {
        tabKey == null -> null

        parts.size == 1 -> ShellTarget(tabKey)

        // A stacked deep link decodes with its parent below the top screen.
        parts.size == 2 && parts[1] == "stack-child" ->
            ShellTarget(tabKey, BrowserStackChild(), backStack = listOf(BrowserStackParent))

        parts.size == 2 -> browserScreens[parts[1]]?.let { ShellTarget(tabKey, it()) }

        parts.size == 3 && parts[1] == "detail" -> ShellTarget(tabKey, BrowserDetail(parts[2]))

        else -> null
    }
}

private class BrowserHarness(val history: FakeBrowserHistory) {
    val bridge: BrowserNavigation<ShellTarget> = BrowserHistoryBridge(
        history = history,
        stateTag = "test-app",
        encode = ::encodeTarget,
        decode = ::decodeUrl,
        fallback = ShellTarget("a"),
    )
    val tick = mutableStateOf(0)
    val tabs = mutableStateOf<List<ShellTab>>(browserTabs)
    val routes = mutableListOf<ShellTarget>()
    var navigator: ShellNavigator? = null
    var outerBacks = 0
    val platformBack = RecordingPlatformBack()
}

@OptIn(ExperimentalTestApi::class)
class SageTabShellBrowserTest {
    private fun ComposeUiTest.setupBrowser(
        initialUrl: String,
        tabs: List<ShellTab> = browserTabs,
    ): BrowserHarness {
        val harness = BrowserHarness(FakeBrowserHistory(initialUrl))
        harness.tabs.value = tabs
        setContent {
            MaterialTheme {
                CompositionLocalProvider(
                    LocalShellBrowserNavigation provides harness.bridge,
                    LocalShellPlatformBack provides harness.platformBack,
                ) {
                    SageTabShell(
                        tabs = harness.tabs.value,
                        widthClass = WidthClass.COMPACT,
                        topBar = run {
                            check(harness.tick.value >= 0)
                            ShellTopBarOptions(
                                menuDescription = "Menu",
                                backDescription = "Back",
                                onMenu = null,
                                actions = {
                                    val navigation = LocalShellNavigator.current
                                    SideEffect { harness.navigator = navigation }
                                },
                            )
                        },
                        onRouteChanged = { harness.routes += it },
                        onOuterBack = { harness.outerBacks++ },
                    )
                }
            }
        }
        settle()
        return harness
    }

    @Test
    fun `encoding ignores a target's back stack`() {
        val target = ShellTarget("b", BrowserDeep, backStack = listOf(BrowserStackParent))
        assertEquals("/b/deep", encodeTarget(target))
        assertEquals("/b/deep", encodeTarget(target.copy(backStack = emptyList())))
    }

    @Test
    fun `a deep link target with a back stack builds root parent child and Back pops it one at a time`() =
        runComposeUiTest {
            val harness = setupBrowser("/b/stack-child?from=share")
            onNodeWithText("B child").assertIsDisplayed()
            // The canonical URL stays the deep child URL, not its parent, while the back stack is
            // only safe on the stack.
            assertEquals(listOf("/b/stack-child"), harness.history.entries.map { it.url })
            assertEquals(0, harness.history.pushes)
            assertEquals(1, harness.history.replaces)
            assertEquals(ShellTarget("b", BrowserStackChild()), harness.routes.last())
            assertTrue(harness.routes.all { it.backStack.isEmpty() })
            runOnIdle { assertTrue(harness.navigator!!.canPop) }

            runOnIdle { harness.navigator!!.back() }
            settle()
            onNodeWithText("B parent").assertIsDisplayed()
            onNodeWithText("B child").assertDoesNotExist()
            assertTrue(harness.routes.all { it.backStack.isEmpty() })
            runOnIdle { assertTrue(harness.navigator!!.canPop) }

            runOnIdle { harness.navigator!!.back() }
            settle()
            onNodeWithText("B root").assertIsDisplayed()
            onNodeWithText("B parent").assertDoesNotExist()
            assertTrue(harness.routes.all { it.backStack.isEmpty() })
            runOnIdle { assertFalse(harness.navigator!!.canPop) }
            assertEquals(ShellTarget("b"), harness.navigator!!.route)
        }

    @Test
    fun `browser Back to a deep link with a back stack returns to the existing child instance`() =
        runComposeUiTest {
            val harness = setupBrowser("/b/stack-child")
            val child = harness.navigator!!.route.screen
            assertTrue(child is BrowserStackChild)
            onNodeWithText("B child").assertIsDisplayed()

            runOnIdle { harness.navigator!!.push(BrowserDetail()) }
            settle()
            onNodeWithText("B detail").assertIsDisplayed()
            assertEquals(
                listOf("/b/stack-child", "/b/detail"),
                harness.history.entries.map { it.url },
            )

            // Browser Back fires popstate to the deep-link URL, whose decoded target carries the
            // back stack; the existing child stays on the stack rather than being rebuilt.
            runOnIdle { harness.navigator!!.back() }
            assertEquals(1, harness.history.backCalls)
            settle()
            onNodeWithText("B detail").assertIsDisplayed()
            runOnIdle { harness.history.settle() }
            settle()
            onNodeWithText("B child").assertIsDisplayed()
            onNodeWithText("B detail").assertDoesNotExist()
            runOnIdle {
                assertSame(child, harness.navigator!!.route.screen)
                assertTrue(harness.navigator!!.canPop)
            }

            runOnIdle { harness.navigator!!.back() }
            settle()
            onNodeWithText("B parent").assertIsDisplayed()
            runOnIdle { assertTrue(harness.navigator!!.canPop) }

            runOnIdle { harness.navigator!!.back() }
            settle()
            onNodeWithText("B root").assertIsDisplayed()
            onNodeWithText("B parent").assertDoesNotExist()
            runOnIdle { assertFalse(harness.navigator!!.canPop) }
        }

    @Test
    fun `startup URL opens tab b showing its deep screen and is rewritten canonically`() =
        runComposeUiTest {
            val harness = setupBrowser("/b/deep?from=share")
            onNodeWithText("B deep").assertIsDisplayed()
            navItem("Tab B").assertIsDisplayed()

            assertEquals(listOf("/b/deep"), harness.history.entries.map { it.url })
            assertEquals(0, harness.history.pushes)
            assertEquals(1, harness.history.replaces)
            assertEquals(true, harness.history.current.state?.get("test-app"))
        }

    @Test
    fun `selecting a tab and pushing a screen each push one entry, with no duplicate on recomposition`() =
        runComposeUiTest {
            val harness = setupBrowser("/a")
            assertEquals(listOf("/a"), harness.history.entries.map { it.url })

            navItem("Tab B").performClick()
            settle()
            assertEquals(listOf("/a", "/b"), harness.history.entries.map { it.url })

            runOnIdle { harness.navigator!!.push(BrowserDetail()) }
            settle()
            assertEquals(listOf("/a", "/b", "/b/detail"), harness.history.entries.map { it.url })
            assertEquals(2, harness.history.pushes)
            assertEquals(1, harness.history.replaces)

            runOnIdle { harness.tick.value++ }
            settle()
            assertEquals(listOf("/a", "/b", "/b/detail"), harness.history.entries.map { it.url })
            assertEquals(2, harness.history.pushes)
        }

    @Test
    fun `an external navigation to a deep screen pushes no duplicate while its tab is pending`() =
        runComposeUiTest {
            val harness = setupBrowser("/b/deep")
            assertNotNull(harness.navigator)
            onNodeWithText("B deep").assertIsDisplayed()

            navItem("Tab A").performClick()
            settle()
            assertEquals(listOf("/b/deep", "/a"), harness.history.entries.map { it.url })
            assertEquals(1, harness.history.pushes)

            // Navigating back to the initial deep entry switches tabs; the route report for the
            // intermediate tab root must be ignored while the target's navigator registers.
            runOnIdle { harness.history.traverseTo(0) }
            settle()
            onNodeWithText("B deep").assertIsDisplayed()
            assertEquals(listOf("/b/deep", "/a"), harness.history.entries.map { it.url })
            assertEquals(1, harness.history.pushes)
        }

    @Test
    fun `in-app Back with no app entry behind pops and replaces the current entry`() =
        runComposeUiTest {
            val harness = setupBrowser("/b/deep")
            val replacesBefore = harness.history.replaces

            onNodeWithContentDescription("Back").performClick()
            settle()
            onNodeWithText("B root").assertIsDisplayed()
            onNodeWithText("B deep").assertDoesNotExist()

            assertEquals(0, harness.history.backCalls)
            assertEquals(0, harness.history.pushes)
            assertEquals(replacesBefore + 1, harness.history.replaces)
            assertEquals(listOf("/b"), harness.history.entries.map { it.url })
        }

    @Test
    fun `in-app Back with an entry behind asks the browser to go back and its popstate moves the shell`() =
        runComposeUiTest {
            val harness = setupBrowser("/a")
            navItem("Tab B").performClick()
            settle()
            runOnIdle { harness.navigator!!.push(BrowserDetail()) }
            settle()
            assertEquals(listOf("/a", "/b", "/b/detail"), harness.history.entries.map { it.url })
            onNodeWithText("B detail").assertIsDisplayed()

            runOnIdle { harness.navigator!!.back() }
            assertEquals(1, harness.history.backCalls)
            assertEquals(2, harness.history.pushes)
            // The shell waits for the browser's popstate rather than popping itself.
            settle()
            onNodeWithText("B detail").assertIsDisplayed()

            runOnIdle { harness.history.settle() }
            settle()
            onNodeWithText("B root").assertIsDisplayed()
            assertEquals(1, harness.history.backCalls)
            assertEquals(2, harness.history.pushes)
            assertEquals(listOf("/a", "/b", "/b/detail"), harness.history.entries.map { it.url })
            assertEquals(1, harness.history.index)
            assertEquals("/b", harness.history.current.url)
        }

    @Test
    fun `popstate to another tab's URL moves the shell and Forward returns`() = runComposeUiTest {
        val harness = setupBrowser("/a")
        navItem("Tab B").performClick()
        settle()
        navItem("Tab C").performClick()
        settle()
        assertEquals(listOf("/a", "/b", "/c"), harness.history.entries.map { it.url })
        onNodeWithText("C root").assertIsDisplayed()

        runOnIdle { harness.history.traverseTo(0) }
        settle()
        onNodeWithText("A root").assertIsDisplayed()

        // Popstate directly onto /c switches to tab c.
        runOnIdle { harness.history.traverseTo(2) }
        settle()
        onNodeWithText("C root").assertIsDisplayed()

        // Going back to /a and pressing Forward walks the history forward again.
        runOnIdle { harness.history.traverseTo(0) }
        settle()
        onNodeWithText("A root").assertIsDisplayed()
        runOnIdle { harness.history.forward() }
        settle()
        onNodeWithText("B root").assertIsDisplayed()
        runOnIdle { harness.history.forward() }
        settle()
        onNodeWithText("C root").assertIsDisplayed()
        assertEquals(listOf("/a", "/b", "/c"), harness.history.entries.map { it.url })
    }

    @Test
    fun `changing the other tabs keeps a pushed screen that has no URL`() = runComposeUiTest {
        val harness = setupBrowser("/b")
        runOnIdle { harness.navigator!!.push(BrowserUnrouted) }
        settle()
        val navigator = harness.navigator

        runOnIdle { harness.tabs.value = browserTabs.filterNot { it.key == "c" } }
        settle()
        onNodeWithText("Unrouted").assertIsDisplayed()

        runOnIdle { harness.tabs.value = browserTabs }
        settle()
        onNodeWithText("Unrouted").assertIsDisplayed()
        assertSame(navigator, harness.navigator)
        assertEquals(listOf("/b"), harness.history.entries.map { it.url })

        // The shell still reports its routes after the changes.
        navItem("Tab C").performClick()
        settle()
        assertEquals(listOf("/b", "/c"), harness.history.entries.map { it.url })
    }

    @Test
    fun `an in-app navigateTo another tab's root pushes its entry`() = runComposeUiTest {
        val harness = setupBrowser("/a")
        runOnIdle { harness.navigator!!.navigateTo(ShellTarget("b")) }
        settle()
        onNodeWithText("B root").assertIsDisplayed()
        assertEquals(listOf("/a", "/b"), harness.history.entries.map { it.url })
        assertEquals(1, harness.history.pushes)
    }

    @Test
    fun `a tab tap supersedes a pending navigateTo and reports resume`() = runComposeUiTest {
        val harness = setupBrowser("/a")
        runOnIdle {
            harness.navigator!!.navigateTo(ShellTarget("b", BrowserDetail()))
            harness.navigator!!.selectTab("c")
        }
        settle()
        onNodeWithText("C root").assertIsDisplayed()
        assertEquals(listOf("/a", "/c"), harness.history.entries.map { it.url })

        navItem("Tab B").performClick()
        settle()
        onNodeWithText("B root").assertIsDisplayed()
        onNodeWithText("B detail").assertDoesNotExist()
        assertEquals(listOf("/a", "/c", "/b"), harness.history.entries.map { it.url })
    }

    @Test
    fun `popstate to a screen already in the stack pops back to that same instance`() =
        runComposeUiTest {
            val harness = setupBrowser("/a")
            navItem("Tab B").performClick()
            settle()
            val detail = BrowserDetail()
            runOnIdle { harness.navigator!!.push(detail) }
            settle()
            runOnIdle { harness.navigator!!.push(BrowserDeep) }
            settle()
            assertEquals(
                listOf("/a", "/b", "/b/detail", "/b/deep"),
                harness.history.entries.map { it.url },
            )

            runOnIdle { harness.history.traverseTo(2) }
            settle()
            onNodeWithText("B detail").assertIsDisplayed()
            runOnIdle { assertSame(detail, harness.navigator!!.route.screen) }

            // The stack is [root, detail]: one pop reaches the root.
            runOnIdle { assertTrue(harness.navigator!!.pop()) }
            settle()
            onNodeWithText("B root").assertIsDisplayed()
            runOnIdle { assertFalse(harness.navigator!!.canPop) }
        }

    @Test
    fun `popstate to a tab root's entry pops to the root although the root screen was pushed again`() =
        runComposeUiTest {
            val harness = setupBrowser("/b")
            runOnIdle { harness.navigator!!.push(BrowserDeep) }
            settle()
            runOnIdle { harness.navigator!!.push(BrowserBRoot) }
            settle()
            assertEquals(listOf("/b", "/b/deep", "/b"), harness.history.entries.map { it.url })
            runOnIdle { assertTrue(harness.navigator!!.canPop) }

            runOnIdle { harness.history.traverseTo(0) }
            settle()

            onNodeWithText("B root").assertIsDisplayed()
            runOnIdle { assertFalse(harness.navigator!!.canPop) }
        }

    @Test
    fun `Back at the home root calls onOuterBack without asking the browser when depth is zero`() =
        runComposeUiTest {
            val harness = setupBrowser("/a")
            onNodeWithText("A root").assertIsDisplayed()

            runOnIdle { harness.navigator!!.back() }
            settle()
            assertEquals(0, harness.history.backCalls)
            assertEquals(1, harness.outerBacks)
        }

    @Test
    fun `popstate to an entry whose tab is gone opens the start tab and rewrites the entry`() = runComposeUiTest {
        val harness = setupBrowser("/a")
        navItem("Tab B").performClick()
        settle()
        navItem("Tab C").performClick()
        settle()
        runOnIdle { harness.tabs.value = browserTabs.filterNot { it.key == "b" } }
        settle()

        runOnIdle { harness.history.traverseTo(1) }
        settle()

        onNodeWithText("A root").assertIsDisplayed()
        assertEquals(listOf("/a", "/a", "/c"), harness.history.entries.map { it.url })
        assertEquals(1, harness.history.index)

        // The next navigation is an entry of its own again.
        navItem("Tab C").performClick()
        settle()
        assertEquals(listOf("/a", "/a", "/c"), harness.history.entries.map { it.url })
        assertEquals(3, harness.history.pushes)
    }

    @Test
    fun `popstate to a gone tab's entry while the start tab shows a pushed screen returns to its root`() =
        runComposeUiTest {
            val harness = setupBrowser("/a")
            navItem("Tab B").performClick()
            settle()
            navItem("Tab A").performClick()
            settle()
            runOnIdle { harness.navigator!!.push(BrowserDeep) }
            settle()
            runOnIdle { harness.tabs.value = browserTabs.filterNot { it.key == "b" } }
            settle()

            runOnIdle { harness.history.traverseTo(1) }
            settle()

            onNodeWithText("A root").assertIsDisplayed()
            assertEquals(listOf("/a", "/a", "/a", "/a/deep"), harness.history.entries.map { it.url })
        }

    @Test
    fun `popstate to a gone tab's entry from the start tab's root only rewrites the entry`() = runComposeUiTest {
        val harness = setupBrowser("/a")
        navItem("Tab B").performClick()
        settle()
        navItem("Tab A").performClick()
        settle()
        runOnIdle { harness.tabs.value = browserTabs.filterNot { it.key == "b" } }
        settle()

        runOnIdle { harness.history.traverseTo(1) }
        settle()

        onNodeWithText("A root").assertIsDisplayed()
        assertEquals(listOf("/a", "/a", "/a"), harness.history.entries.map { it.url })

        // The rewrite is done, so the next navigation pushes.
        runOnIdle { harness.navigator!!.push(BrowserDeep) }
        settle()
        assertEquals(listOf("/a", "/a", "/a/deep"), harness.history.entries.map { it.url })
    }

    @Test
    fun `a startup URL whose tab is gone opens the start tab with one entry`() = runComposeUiTest {
        val harness = setupBrowser("/b/deep", tabs = browserTabs.filterNot { it.key == "b" })

        onNodeWithText("A root").assertIsDisplayed()
        assertEquals(listOf("/a"), harness.history.entries.map { it.url })
        assertEquals(0, harness.history.pushes)
    }

    @Test
    fun `pushOrReturnTo an open page adds its entry, and Back and Forward follow the entries`() = runComposeUiTest {
        val harness = setupBrowser("/b")
        val opened = BrowserDetail("3")
        listOf(BrowserDetail("5"), opened, BrowserDetail("4"), BrowserDetail("3")).forEach { page ->
            runOnIdle { harness.navigator!!.pushOrReturnTo(page) }
            settle()
        }
        val urls = listOf("/b", "/b/detail/5", "/b/detail/3", "/b/detail/4", "/b/detail/3")
        assertEquals(urls, harness.history.entries.map { it.url })
        assertEquals(4, harness.history.index)
        runOnIdle { assertSame(opened, harness.navigator!!.route.screen) }

        // The shell's Back is the browser's: to the page the link was on, not to page 5 below on the stack.
        // Returning closed that page, so it opens from its address, on the tab's root.
        runOnIdle { harness.navigator!!.back() }
        settle()
        runOnIdle { harness.history.settle() }
        settle()
        assertEquals(1, harness.history.backCalls)
        assertRoute(harness, BrowserDetail("4"))

        runOnIdle { harness.history.forward() }
        settle()
        assertRoute(harness, BrowserDetail("3"))
        assertEquals(urls, harness.history.entries.map { it.url })
        assertEquals(4, harness.history.index)

        runOnIdle { assertTrue(harness.navigator!!.pop()) }
        settle()
        onNodeWithText("B root").assertIsDisplayed()
    }

    @Test
    fun `pushOrReturnTo the tab root adds its entry and Back returns to the page left`() = runComposeUiTest {
        val harness = setupBrowser("/b")
        runOnIdle { harness.navigator!!.pushOrReturnTo(BrowserDetail("5")) }
        settle()
        runOnIdle { harness.navigator!!.pushOrReturnTo(BrowserBRoot) }
        settle()
        onNodeWithText("B root").assertIsDisplayed()
        assertEquals(listOf("/b", "/b/detail/5", "/b"), harness.history.entries.map { it.url })
        runOnIdle { assertFalse(harness.navigator!!.canPop) }

        runOnIdle { harness.history.traverseTo(1) }
        settle()
        assertRoute(harness, BrowserDetail("5"))
        runOnIdle { harness.history.forward() }
        settle()
        assertRoute(harness, null)
        assertEquals(listOf("/b", "/b/detail/5", "/b"), harness.history.entries.map { it.url })
    }

    @Test
    fun `pushOrReturnTo the page on top adds no entry`() = runComposeUiTest {
        val harness = setupBrowser("/b/detail/5")
        val writes = harness.history.pushes + harness.history.replaces
        runOnIdle { harness.navigator!!.pushOrReturnTo(BrowserDetail("5")) }
        settle()
        assertEquals(listOf("/b/detail/5"), harness.history.entries.map { it.url })
        assertEquals(writes, harness.history.pushes + harness.history.replaces)
    }

    @Test
    fun `pushOrReturnTo queued for a tab writes one entry`() = runComposeUiTest {
        val harness = setupBrowser("/a")
        runOnIdle {
            harness.navigator!!.selectTab("b")
            harness.navigator!!.pushOrReturnTo(BrowserDetail("3"))
        }
        settle()
        assertEquals(listOf("/a", "/b/detail/3"), harness.history.entries.map { it.url })
    }

    private fun ComposeUiTest.assertRoute(harness: BrowserHarness, screen: Screen?) =
        runOnIdle { assertEquals(ShellTarget("b", screen), harness.navigator!!.route) }
}

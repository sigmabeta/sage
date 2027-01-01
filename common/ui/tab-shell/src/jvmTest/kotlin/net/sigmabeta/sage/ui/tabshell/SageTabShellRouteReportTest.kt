package net.sigmabeta.sage.ui.tabshell

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.saveable.SaveableStateRegistry
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import cafe.adriel.voyager.core.screen.Screen
import net.sigmabeta.sage.list.WidthClass
import net.sigmabeta.sage.ui.navscaffold.ShellNavItem
import net.sigmabeta.sage.webshell.BrowserHistoryBridge
import net.sigmabeta.sage.webshell.BrowserNavigation
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotSame
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** What a filtered screen in composition lets a test see and do. */
private class ShownFilter(val viewModel: ViewModel, val setFilter: (String?) -> Unit)

private class FilterViewModel : ViewModel()

/** Every filtered screen composed right now, by the key it was pushed with. */
private val shownFilters = mutableMapOf<String, ShownFilter>()

/** Shows [name] with a filter the user can change, and reports the filter as part of its address. */
@Composable
private fun FilterContent(key: String, name: String, initial: String?, route: (String?) -> Screen) {
    var filter by rememberSaveable { mutableStateOf(initial) }
    val viewModel = viewModel { FilterViewModel() }
    DisposableEffect(viewModel) {
        val shown = ShownFilter(viewModel) { filter = it }
        shownFilters[key] = shown
        onDispose { if (shownFilters[key] === shown) shownFilters -= key }
    }
    ReportShellRoute(route(filter))
    Text("$name filter=$filter")
}

/** `/tab/list/name` or, filtered, `/tab/list/name?x=filter`. */
private data class FilterList(val name: String, val filter: String? = null) : Screen {
    override val key: String get() = "list/$name/$filter"

    @Composable
    override fun Content() = FilterContent(key, name, filter) { FilterList(name, it) }
}

/** The home tab's root, whose filtered form is another screen: `/home` and `/home?x=filter`. */
private object FilterRoot : Screen {
    override val key: String = "home-root"

    @Composable
    override fun Content() = FilterContent(key, "root", null) { it?.let(::FilteredHome) ?: FilterRoot }
}

private data class FilteredHome(val filter: String) : Screen {
    override val key: String get() = "home/$filter"

    @Composable
    override fun Content() = FilterContent(key, "root", filter) { it?.let(::FilteredHome) ?: FilterRoot }
}

/** Reports its route only while it is filtered: `/tab/some/name` and `/tab/some/name?x=filter`. */
private data class SometimesReports(val name: String, val filter: String? = null) : Screen {
    override val key: String get() = "some/$name/$filter"

    @Composable
    override fun Content() {
        var chosen by rememberSaveable { mutableStateOf(filter) }
        val viewModel = viewModel { FilterViewModel() }
        DisposableEffect(viewModel) {
            shownFilters[key] = ShownFilter(viewModel) { chosen = it }
            onDispose { shownFilters -= key }
        }
        chosen?.let { ReportShellRoute(SometimesReports(name, it)) }
        Text("$name chosen=$chosen")
    }
}

/** Reports nothing. */
private data class Plain(val name: String) : Screen {
    override val key: String get() = "plain/$name"

    @Composable
    override fun Content() = Text("Plain $name")
}

private class ReportTab(key: String, label: String, root: Screen) :
    ShellTab(
        navItem = ShellNavItem(key = key, label = label, icon = { Box(Modifier.size(24.dp)) }),
        root = root,
    )

private val reportTabs = listOf(
    ReportTab("home", "Home tab", FilterRoot),
    ReportTab("other", "Other tab", Plain("other-root")),
)

private fun encodeReport(target: ShellTarget): String = "/${target.tabKey}" + when (val screen = target.screen) {
    is FilterList -> "/list/${screen.name}" + screen.filter?.let { "?x=$it" }.orEmpty()
    is SometimesReports -> "/some/${screen.name}" + screen.filter?.let { "?x=$it" }.orEmpty()
    is FilteredHome -> "?x=${screen.filter}"
    is Plain -> "/plain/${screen.name}"
    else -> ""
}

private fun decodeReport(location: String): ShellTarget? {
    val parts = location.substringBefore('?').split('/').filter { it.isNotEmpty() }
    val filter = location.substringAfter("?x=", "").ifEmpty { null }
    val tabKey = parts.firstOrNull() ?: return null
    val screen = when (parts.getOrNull(1)) {
        "list" -> FilterList(parts[2], filter)
        "some" -> SometimesReports(parts[2], filter)
        "plain" -> Plain(parts[2])
        else -> filter?.let(::FilteredHome)
    }
    return ShellTarget(tabKey, screen)
}

private class ReportHarness(url: String?) {
    val history = FakeBrowserHistory(url ?: "/home")
    val bridge: BrowserNavigation<ShellTarget>? = url?.let {
        BrowserHistoryBridge(
            history = history,
            stateTag = "test-app",
            encode = ::encodeReport,
            decode = ::decodeReport,
            fallback = ShellTarget("home"),
        )
    }
    val routes = mutableListOf<ShellTarget>()
    lateinit var navigator: ShellNavigator
    var registry by mutableStateOf(newRegistry(null))
    var isShown by mutableStateOf(true)

    val urls: List<String> get() = history.entries.map { it.url }
    val writes: Int get() = history.pushes + history.replaces

    fun newRegistry(restored: Map<String, List<Any?>>?): SaveableStateRegistry =
        SaveableStateRegistry(restoredValues = restored, canBeSaved = { true })
}

private const val MID_SLIDE_MS = 60L

/** [ReportShellRoute] in the real shell, over the real [BrowserHistoryBridge]. */
@OptIn(ExperimentalTestApi::class)
class SageTabShellRouteReportTest {
    /** The shell with [url] loaded in a browser, or on a host without one when [url] is null. */
    private fun ComposeUiTest.setup(url: String?): ReportHarness {
        shownFilters.clear()
        val harness = ReportHarness(url)
        val topBar = ShellTopBarOptions(
            menuDescription = "Menu",
            backDescription = "Back",
            onMenu = null,
            actions = {
                val navigator = LocalShellNavigator.current
                SideEffect { harness.navigator = navigator }
            },
        )
        setContent {
            MaterialTheme {
                if (harness.isShown) {
                    CompositionLocalProvider(
                        LocalSaveableStateRegistry provides harness.registry,
                        LocalShellBrowserNavigation provides harness.bridge,
                    ) {
                        SageTabShell(
                            tabs = reportTabs,
                            widthClass = WidthClass.COMPACT,
                            topBar = topBar,
                            onRouteChanged = { harness.routes += it },
                        )
                    }
                }
            }
        }
        settle()
        return harness
    }

    private fun ComposeUiTest.act(block: () -> Unit) {
        runOnIdle(block)
        settle()
    }

    private fun ComposeUiTest.filter(key: String, value: String?) = act { shownFilters.getValue(key).setFilter(value) }

    /** Browser Back, or the shell's: the request and the popstate it causes. */
    private fun ComposeUiTest.back(harness: ReportHarness) {
        act { harness.navigator.back() }
        act { harness.history.settle() }
    }

    private fun ComposeUiTest.recreateHost(harness: ReportHarness) {
        @Suppress("UNCHECKED_CAST")
        val saved = runOnIdle { copyOf(harness.registry.performSave()) as Map<String, List<Any?>> }
        act { harness.isShown = false }
        act {
            harness.registry = harness.newRegistry(saved)
            harness.isShown = true
        }
    }

    /** `/home`, then list a filtered by 1, then plain b on top of it. */
    private fun ComposeUiTest.setupCovered(): Pair<ReportHarness, ShownFilter> {
        val harness = setup("/home")
        act { harness.navigator.push(FilterList("a")) }
        filter(LIST_A, "1")
        val shown = shownFilters.getValue(LIST_A)
        act { harness.navigator.push(Plain("b")) }
        assertEquals(listOf("/home", "/home/list/a?x=1", "/home/plain/b"), harness.urls)
        return harness to shown
    }

    /** List a is on top with filter 1: the screen that was there before, not a new one. */
    private fun ComposeUiTest.assertSameListA(harness: ReportHarness, shown: ShownFilter) {
        onNodeWithText("a filter=1").assertIsDisplayed()
        runOnIdle {
            assertSame(shown.viewModel, shownFilters.getValue(LIST_A).viewModel)
            assertEquals(ShellTarget("home", FilterList("a", "1")), harness.navigator.route)
            assertTrue(harness.navigator.canPop)
        }
    }

    // region the current entry ---------------------------------------------------------------------

    @Test
    fun `a report rewrites the current entry and adds none`() = runComposeUiTest {
        val harness = setup("/home")
        act { harness.navigator.push(FilterList("a")) }
        val pushes = harness.history.pushes

        filter(LIST_A, "1")

        assertEquals(listOf("/home", "/home/list/a?x=1"), harness.urls)
        assertEquals(pushes, harness.history.pushes)
        // One Back leaves it.
        back(harness)
        onNodeWithText("root filter=null").assertIsDisplayed()
        assertEquals("/home", harness.history.current.url)
    }

    @Test
    fun `an equal report writes nothing`() = runComposeUiTest {
        val harness = setup("/home")
        act { harness.navigator.push(FilterList("a")) }
        val writesAtFirst = harness.writes
        // Its first report was the screen itself.
        filter(LIST_A, null)
        assertEquals(writesAtFirst, harness.writes)

        filter(LIST_A, "1")
        assertEquals(writesAtFirst + 1, harness.writes)

        // Composed again, it reports a new, equal screen.
        act { harness.navigator.push(Plain("b")) }
        val writes = harness.writes
        back(harness)
        onNodeWithText("a filter=1").assertIsDisplayed()
        assertEquals(writes, harness.writes)
    }

    @Test
    fun `clearing the filter gives the original address back`() = runComposeUiTest {
        val harness = setup("/home")
        filter(ROOT, "1")
        assertEquals(listOf("/home?x=1"), harness.urls)
        filter(ROOT, null)
        assertEquals(listOf("/home"), harness.urls)
        runOnIdle { assertEquals(ShellTarget("home"), harness.navigator.route) }
    }

    @Test
    fun `a host without a browser only changes the route`() = runComposeUiTest {
        val harness = setup(null)
        act { harness.navigator.push(FilterList("a")) }
        filter(LIST_A, "1")

        runOnIdle { assertEquals(ShellTarget("home", FilterList("a", "1")), harness.navigator.route) }
        act { harness.navigator.push(Plain("b")) }
        act { harness.navigator.back() }
        onNodeWithText("a filter=1").assertIsDisplayed()
        assertEquals(0, harness.writes)
    }

    @Test
    fun `an in-place change is no route change`() = runComposeUiTest {
        val harness = setup("/home")
        act { harness.navigator.push(FilterList("a")) }
        val before = harness.routes.toList()
        assertEquals(listOf(ShellTarget("home"), ShellTarget("home", FilterList("a"))), before)

        filter(LIST_A, "1")
        filter(LIST_A, "2")
        assertEquals(before, harness.routes)

        // Coming back is one, with the address the screen has now.
        act { harness.navigator.push(Plain("b")) }
        back(harness)
        assertEquals(ShellTarget("home", FilterList("a", "2")), harness.routes.last())
        assertEquals(before.size + 2, harness.routes.size)
    }

    // endregion

    // region coming back -----------------------------------------------------------------------------

    @Test
    fun `browser Back returns to the existing screen with its state and view model`() = runComposeUiTest {
        val (harness, shown) = setupCovered()
        val writes = harness.writes

        act { harness.history.traverseTo(1) }

        assertSameListA(harness, shown)
        assertEquals(writes, harness.writes)
        back(harness)
        onNodeWithText("root filter=null").assertIsDisplayed()
    }

    @Test
    fun `the top bar's Back arrow returns to the existing screen`() = runComposeUiTest {
        val (harness, shown) = setupCovered()

        onNodeWithContentDescription("Back").performClick()
        settle()
        act { harness.history.settle() }

        assertSameListA(harness, shown)
        assertEquals("/home/list/a?x=1", harness.history.current.url)
    }

    @Test
    fun `a jump back over several entries returns to the existing screen`() = runComposeUiTest {
        val (harness, shown) = setupCovered()
        act { harness.navigator.push(Plain("c")) }
        act { harness.navigator.push(Plain("d")) }

        act { harness.history.traverseTo(1) }

        assertSameListA(harness, shown)
        assertEquals(5, harness.history.entries.size)
    }

    @Test
    fun `Forward and Back again end at the reported address`() = runComposeUiTest {
        val (harness, shown) = setupCovered()
        act { harness.history.traverseTo(1) }
        assertSameListA(harness, shown)

        act { harness.history.forward() }
        onNodeWithText("Plain b").assertIsDisplayed()
        act { harness.history.traverseTo(1) }

        onNodeWithText("a filter=1").assertIsDisplayed()
        assertEquals(listOf("/home", "/home/list/a?x=1", "/home/plain/b"), harness.urls)
    }

    @Test
    fun `Forward and Back again return to a tab root that reported`() = runComposeUiTest {
        val harness = setup("/home")
        filter(ROOT, "1")
        val shown = shownFilters.getValue(ROOT)
        act { harness.navigator.push(Plain("b")) }

        repeat(2) {
            act { harness.history.traverseTo(0) }
            onNodeWithText("root filter=1").assertIsDisplayed()
            runOnIdle {
                assertSame(shown.viewModel, shownFilters.getValue(ROOT).viewModel)
                assertFalse(harness.navigator.canPop)
            }
            act { harness.history.forward() }
            onNodeWithText("Plain b").assertIsDisplayed()
        }
        assertEquals(listOf("/home?x=1", "/home/plain/b"), harness.urls)
    }

    @Test
    fun `the last of several reports counts`() = runComposeUiTest {
        val harness = setup("/home")
        act { harness.navigator.push(FilterList("a")) }
        listOf("3", "2", "1").forEach { filter(LIST_A, it) }
        val shown = shownFilters.getValue(LIST_A)
        act { harness.navigator.push(Plain("b")) }
        assertEquals(listOf("/home", "/home/list/a?x=1", "/home/plain/b"), harness.urls)

        back(harness)

        assertSameListA(harness, shown)
    }

    @Test
    fun `a tab root's report is still its address after a tab switch`() = runComposeUiTest {
        val harness = setup("/home")
        filter(ROOT, "1")
        navItem("Other tab").performClick()
        settle()

        act { harness.history.traverseTo(0) }
        onNodeWithText("root filter=1").assertIsDisplayed()
        runOnIdle { assertFalse(harness.navigator.canPop) }

        navItem("Other tab").performClick()
        settle()
        navItem("Home tab").performClick()
        settle()
        assertEquals(listOf("/home?x=1", "/other", "/home?x=1"), harness.urls)
    }

    @Test
    fun `Back leaves a screen that reports the address of the one below it`() = runComposeUiTest {
        val harness = setup("/home")
        act { harness.navigator.push(FilterList("a", "1")) }
        val below = shownFilters.getValue("list/a/1")
        act { harness.navigator.push(FilterList("a", "2")) }
        filter("list/a/2", "1")
        assertEquals(listOf("/home", "/home/list/a?x=1", "/home/list/a?x=1"), harness.urls)

        back(harness)

        runOnIdle {
            assertEquals(setOf("list/a/1"), shownFilters.keys)
            assertSame(below.viewModel, shownFilters.getValue("list/a/1").viewModel)
        }
        back(harness)
        onNodeWithText("root filter=null").assertIsDisplayed()
    }

    @Test
    fun `Back returns to a screen that reports its tab root's address`() = runComposeUiTest {
        val harness = setup("/home?x=1")
        filter("home/1", null)
        val shown = shownFilters.getValue("home/1")
        assertEquals(listOf("/home"), harness.urls)
        act { harness.navigator.push(Plain("b")) }

        back(harness)

        runOnIdle { assertSame(shown.viewModel, shownFilters.getValue("home/1").viewModel) }
        // The app's own request for the tab root still goes there.
        act { harness.navigator.navigateTo(ShellTarget("home")) }
        runOnIdle { assertFalse(harness.navigator.canPop) }
    }

    // endregion

    // region the original address ----------------------------------------------------------------------

    @Test
    fun `navigateTo the original screen returns to it as it is, under the address it shows`() = runComposeUiTest {
        val (harness, shown) = setupCovered()

        act { harness.navigator.navigateTo(ShellTarget("home", FilterList("a"))) }

        assertSameListA(harness, shown)
        assertEquals(
            listOf("/home", "/home/list/a?x=1", "/home/plain/b", "/home/list/a?x=1"),
            harness.urls,
        )
    }

    @Test
    fun `navigateTo the original screen while it is on top changes nothing`() = runComposeUiTest {
        val harness = setup("/home")
        act { harness.navigator.push(FilterList("a")) }
        filter(LIST_A, "1")
        val shown = shownFilters.getValue(LIST_A)
        val writes = harness.writes

        act { harness.navigator.navigateTo(ShellTarget("home", FilterList("a"))) }
        act { harness.navigator.push(FilterList("a", "1")) }

        assertSameListA(harness, shown)
        assertEquals(writes, harness.writes)
    }

    @Test
    fun `an entry with the original address shows the screen as it is and is rewritten`() = runComposeUiTest {
        val (harness, shown) = setupCovered()
        // The user types the address, or follows a link to it, within the page.
        runOnIdle { harness.history.push(emptyMap(), "/home/list/a") }

        act { harness.history.traverseTo(3) }

        assertSameListA(harness, shown)
        assertEquals("/home/list/a?x=1", harness.history.current.url)
        assertEquals(4, harness.history.entries.size)
    }

    @Test
    fun `the same address typed while the screen is on top is rewritten`() = runComposeUiTest {
        val harness = setup("/home")
        act { harness.navigator.push(FilterList("a")) }
        filter(LIST_A, "1")
        val shown = shownFilters.getValue(LIST_A)
        runOnIdle { harness.history.push(emptyMap(), "/home/list/a") }

        act { harness.history.traverseTo(2) }

        assertSameListA(harness, shown)
        assertEquals(listOf("/home", "/home/list/a?x=1", "/home/list/a?x=1"), harness.urls)

        // The rewrite is done, so the next navigation adds an entry.
        act { harness.navigator.push(Plain("b")) }
        assertEquals("/home/plain/b", harness.history.current.url)
        assertEquals(4, harness.history.entries.size)
    }

    // endregion

    // region loading, and reports at the wrong moment ---------------------------------------------------

    @Test
    fun `a reload opens the screen the address names`() = runComposeUiTest {
        val harness = setup("/home/list/a?x=1")

        onNodeWithText("a filter=1").assertIsDisplayed()
        assertEquals(listOf("/home/list/a?x=1"), harness.urls)
        runOnIdle {
            assertEquals(ShellTarget("home", FilterList("a", "1")), harness.navigator.route)
            assertTrue(harness.navigator.canPop)
        }
    }

    @Test
    fun `a report while its screen leaves writes nothing`() = runComposeUiTest {
        val harness = setup("/home")
        act { harness.navigator.push(FilterList("a")) }
        val leaving = shownFilters.getValue(LIST_A)
        mainClock.autoAdvance = false
        runOnIdle { harness.navigator.push(Plain("b")) }
        mainClock.advanceTimeBy(MID_SLIDE_MS)
        runOnIdle {
            assertTrue(LIST_A in shownFilters)
            leaving.setFilter("1")
        }
        mainClock.advanceTimeBy(MID_SLIDE_MS)
        mainClock.autoAdvance = true
        settle()
        assertEquals(listOf("/home", "/home/list/a", "/home/plain/b"), harness.urls)

        // Its entry is still known, and gets the address once the screen is back.
        back(harness)
        assertSameListA(harness, leaving)
        assertEquals(listOf("/home", "/home/list/a?x=1", "/home/plain/b"), harness.urls)
    }

    @Test
    fun `a filter chosen in the same moment as a push writes nothing to the new entry`() = runComposeUiTest {
        val harness = setup("/home")
        act { harness.navigator.push(FilterList("a")) }
        filter(LIST_A, "2")
        val shown = shownFilters.getValue(LIST_A)

        act {
            shown.setFilter("1")
            harness.navigator.push(Plain("b"))
        }
        assertEquals("/home/plain/b", harness.history.current.url)

        back(harness)
        assertSameListA(harness, shown)
        assertEquals("/home/list/a?x=1", harness.history.current.url)
    }

    @Test
    fun `a report while a popstate is applied writes nothing to the entry reached`() = runComposeUiTest {
        val harness = setup("/home")
        act { harness.navigator.push(FilterList("a")) }
        val shown = shownFilters.getValue(LIST_A)
        val writes = harness.writes

        act {
            shown.setFilter("1")
            harness.history.traverseTo(0)
        }

        onNodeWithText("root filter=null").assertIsDisplayed()
        assertEquals(listOf("/home", "/home/list/a"), harness.urls)
        assertEquals(writes, harness.writes)
    }

    @Test
    fun `a tab root's report while a navigation waits for its tab writes nothing`() = runComposeUiTest {
        val harness = setup("/other")
        // Home's root composes, and reports, for the frame before its pushed screen opens.
        act { harness.navigator.navigateTo(ShellTarget("home", FilterList("a", "1"))) }

        onNodeWithText("a filter=1").assertIsDisplayed()
        assertEquals(listOf("/other", "/home/list/a?x=1"), harness.urls)
        assertEquals(1, harness.history.replaces, "only the loaded address was rewritten")
    }

    // endregion

    // region how long a report lasts --------------------------------------------------------------------

    @Test
    fun `a report is forgotten when its screen leaves the stack`() = runComposeUiTest {
        val harness = setup("/home")
        act { harness.navigator.push(FilterList("a")) }
        filter(LIST_A, "1")
        val old = shownFilters.getValue(LIST_A)
        back(harness)

        act { harness.navigator.push(FilterList("a")) }

        onNodeWithText("a filter=null").assertIsDisplayed()
        assertEquals(listOf("/home", "/home/list/a"), harness.urls)
        runOnIdle {
            assertNotSame(old.viewModel, shownFilters.getValue(LIST_A).viewModel)
            assertEquals(ShellTarget("home", FilterList("a")), harness.navigator.route)
            // The new screen's own report hides an old one a moment later; this was read before it.
            assertEquals(ShellTarget("home", FilterList("a")), harness.routes.last())
        }
    }

    @Test
    fun `a tab reopened at its root forgets its pushed screen's report`() = runComposeUiTest {
        val harness = setup("/home")
        act { harness.navigator.push(FilterList("a")) }
        filter(LIST_A, "1")
        navItem("Other tab").performClick()
        settle()

        act { harness.navigator.navigateTo(ShellTarget("home", FilterList("a"))) }

        onNodeWithText("a filter=null").assertIsDisplayed()
        assertEquals("/home/list/a", harness.history.current.url)
        assertEquals(ShellTarget("home", FilterList("a")), harness.routes.last())
    }

    @Test
    fun `a screen that reports only sometimes reopens without its old report`() = runComposeUiTest {
        val harness = setup("/home")
        val screen = SometimesReports("a")
        fun assertOriginal() {
            onNodeWithText("a chosen=null").assertIsDisplayed()
            assertEquals("/home/some/a", harness.history.current.url)
            runOnIdle { assertEquals(ShellTarget("home", screen), harness.navigator.route) }
            assertEquals(ShellTarget("home", screen), harness.routes.last())
        }
        act { harness.navigator.push(screen) }
        filter(screen.key, "1")
        assertEquals("/home/some/a?x=1", harness.history.current.url)

        back(harness)
        act { harness.navigator.push(screen) }
        assertOriginal()

        filter(screen.key, "1")
        navItem("Other tab").performClick()
        settle()
        act { harness.navigator.navigateTo(ShellTarget("home", screen)) }
        assertOriginal()
    }

    @Test
    fun `a covered screen's report survives a recreated host`() = runComposeUiTest {
        val harness = setup(null)
        act { harness.navigator.push(FilterList("a")) }
        filter(LIST_A, "1")
        act { harness.navigator.push(Plain("b")) }

        recreateHost(harness)
        onNodeWithText("Plain b").assertIsDisplayed()
        // Only the restored report can match this target to the screen opened as list a, unfiltered.
        act { harness.navigator.navigateTo(ShellTarget("home", FilterList("a", "1"))) }

        onNodeWithText("a filter=1").assertIsDisplayed()
        runOnIdle {
            assertEquals(setOf(LIST_A), shownFilters.keys)
            assertEquals(ShellTarget("home", FilterList("a", "1")), harness.navigator.route)
        }
    }

    // endregion

    // region returning to an open screen ------------------------------------------------------------------

    @Test
    fun `pushOrReturnTo the original page returns to it with what it reported`() = runComposeUiTest {
        val (harness, shown) = setupCovered()

        act { harness.navigator.pushOrReturnTo(FilterList("a")) }

        assertSameListA(harness, shown)
        assertEquals(ShellTarget("home", FilterList("a", "1")), harness.routes.last())
        assertEquals(
            listOf("/home", "/home/list/a?x=1", "/home/plain/b", "/home/list/a?x=1"),
            harness.urls,
        )
    }

    @Test
    fun `pushOrReturnTo the reported page returns to the screen that reported it`() = runComposeUiTest {
        val (harness, shown) = setupCovered()

        act { harness.navigator.pushOrReturnTo(FilterList("a", "1")) }

        assertSameListA(harness, shown)
        runOnIdle { assertEquals(setOf(LIST_A), shownFilters.keys) }
    }

    @Test
    fun `openInPlace the page right behind goes back to it although it reported`() = runComposeUiTest {
        val (harness, shown) = setupCovered()
        val urls = harness.urls

        act { harness.navigator.openInPlace(FilterList("a")) }
        act { harness.history.settle() }

        assertSameListA(harness, shown)
        assertEquals(1, harness.history.index)
        assertEquals(urls, harness.urls)
    }

    @Test
    fun `openInPlace a page further down that reported gets its address`() = runComposeUiTest {
        val (harness, shown) = setupCovered()
        act { harness.navigator.push(Plain("c")) }

        act { harness.navigator.openInPlace(FilterList("a")) }

        assertSameListA(harness, shown)
        assertEquals(listOf("/home", "/home/list/a?x=1", "/home/plain/b", "/home/list/a?x=1"), harness.urls)
    }

    @Test
    fun `pushOrReturnTo what the top screen shows does nothing`() = runComposeUiTest {
        val harness = setup("/home")
        act { harness.navigator.push(FilterList("a")) }
        filter(LIST_A, "1")
        val shown = shownFilters.getValue(LIST_A)
        val writes = harness.writes

        act { harness.navigator.pushOrReturnTo(FilterList("a")) }
        act { harness.navigator.pushOrReturnTo(FilterList("a", "1")) }

        assertSameListA(harness, shown)
        assertEquals(writes, harness.writes)
    }

    @Test
    fun `pushOrReturnTo the tab root returns to it with what it reported`() = runComposeUiTest {
        val harness = setup("/home")
        filter(ROOT, "1")
        listOf(FilterRoot, FilteredHome("1")).forEach { page ->
            act { harness.navigator.push(Plain("b")) }
            act { harness.navigator.pushOrReturnTo(page) }

            onNodeWithText("root filter=1").assertIsDisplayed()
            runOnIdle { assertFalse(harness.navigator.canPop) }
            assertEquals("/home?x=1", harness.history.current.url)
        }
    }

    @Test
    fun `pushOrReturnTo the tab root stops at a screen above it that reports the root`() = runComposeUiTest {
        val harness = setup("/home?x=1")
        filter("home/1", null)
        val shown = shownFilters.getValue("home/1")
        act { harness.navigator.push(Plain("b")) }

        act { harness.navigator.pushOrReturnTo(FilterRoot) }

        runOnIdle {
            assertSame(shown.viewModel, shownFilters.getValue("home/1").viewModel)
            assertTrue(harness.navigator.canPop)
        }
    }

    // endregion

    private companion object {
        const val LIST_A = "list/a/null"
        const val ROOT = "home-root"
    }
}

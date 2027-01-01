package net.sigmabeta.sage.ui.navscaffold

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.WindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import net.sigmabeta.sage.list.WidthClass
import net.sigmabeta.sage.ui.composables.SageTopBar
import net.sigmabeta.sage.ui.composables.TopBarLeading
import net.sigmabeta.sage.ui.composables.TopBarScroll
import net.sigmabeta.sage.ui.composables.rememberTopBarScroll
import net.sigmabeta.sage.ui.composables.steadyBarInsets
import net.sigmabeta.sage.ui.list.LocalListBottomInset
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

private const val OVERLAY_TAG = "bottom-overlay"
private const val PLAIN_RAIL_TAG = "plain-nav-rail"

@OptIn(ExperimentalTestApi::class)
class SageNavScaffoldTest {
    private val items = listOf(
        ShellNavItem(key = "home", label = "Home", icon = { NavIconBox() }),
        ShellNavItem(key = "search", label = "Search", icon = { NavIconBox() }),
        ShellNavItem(
            key = "profile",
            label = "Profile",
            icon = { NavIconBox() },
            placement = ShellNavPlacement.RailOnly,
        ),
    )

    @Composable
    private fun NavIconBox() {
        Box(Modifier.size(24.dp))
    }

    @Composable
    private fun TestScaffold(
        widthClass: WidthClass,
        navItems: List<ShellNavItem> = items,
        chrome: ShellChrome = ShellChrome.Default,
        selectedKey: String? = "home",
        onSelect: (String) -> Unit = {},
        bottomOverlay: (@Composable () -> Unit)? = null,
        content: @Composable () -> Unit = { Text("Content", Modifier.testTag("content")) },
    ) {
        val topBarScroll = rememberTopBarScroll()
        SageNavScaffold(
            navItems = navItems,
            selectedKey = selectedKey,
            onSelect = onSelect,
            widthClass = widthClass,
            chrome = chrome,
            topBarScroll = topBarScroll,
            topBar = { Text("Top bar", Modifier.testTag("top-bar")) },
            bottomOverlay = bottomOverlay,
            content = content,
        )
    }

    @Composable
    private fun InsetProbe(onInset: (Dp) -> Unit) {
        val inset = LocalListBottomInset.current
        SideEffect { onInset(inset) }
    }

    @Composable
    private fun FixedOverlay() {
        Box(Modifier.width(200.dp).height(64.dp).testTag(OVERLAY_TAG))
    }

    private fun ComposeUiTest.settle() {
        mainClock.advanceTimeBy(3_000)
        waitForIdle()
    }

    @Test
    fun `a compact window shows a bottom bar without rail-only items`() = runComposeUiTest {
        setContent { MaterialTheme { TestScaffold(widthClass = WidthClass.COMPACT) } }
        onNodeWithTag(NAV_RAIL_TAG).assertDoesNotExist()
        onNodeWithTag(NAV_BAR_TAG).assertExists()
        onNodeWithText("Home").assertIsDisplayed()
        onNodeWithText("Search").assertIsDisplayed()
        onNodeWithText("Profile").assertDoesNotExist()
    }

    @Test
    fun `a medium window shows a rail with every item`() = runComposeUiTest {
        setContent { MaterialTheme { TestScaffold(widthClass = WidthClass.MEDIUM) } }
        onNodeWithTag(NAV_RAIL_TAG).assertExists()
        onNodeWithTag(NAV_BAR_TAG).assertDoesNotExist()
        onNodeWithText("Home").assertIsDisplayed()
        onNodeWithText("Search").assertIsDisplayed()
        onNodeWithText("Profile").assertIsDisplayed()
    }

    @Test
    fun `hiding the nav bar hides both the rail and the bottom bar`() = runComposeUiTest {
        setContent {
            MaterialTheme {
                TestScaffold(
                    widthClass = WidthClass.COMPACT,
                    chrome = ShellChrome(showNavBar = false),
                )
            }
        }
        onNodeWithTag(NAV_RAIL_TAG).assertDoesNotExist()
        onNodeWithTag(NAV_BAR_TAG).assertDoesNotExist()
        onNodeWithText("Home").assertDoesNotExist()
    }

    @Test
    fun `hiding the nav bar hides the rail on a wide window too`() = runComposeUiTest {
        setContent {
            MaterialTheme {
                TestScaffold(
                    widthClass = WidthClass.MEDIUM,
                    chrome = ShellChrome(showNavBar = false),
                )
            }
        }
        onNodeWithTag(NAV_RAIL_TAG).assertDoesNotExist()
        onNodeWithTag(NAV_BAR_TAG).assertDoesNotExist()
    }

    @Test
    fun `the top bar shows by default and hides when chrome requests it`() = runComposeUiTest {
        setContent {
            MaterialTheme { TestScaffold(widthClass = WidthClass.COMPACT) }
        }
        onNodeWithTag("top-bar").assertIsDisplayed()
        onNodeWithTag("content").assertIsDisplayed()
    }

    @Test
    fun `showTopBar false hides the top bar`() = runComposeUiTest {
        setContent {
            MaterialTheme {
                TestScaffold(
                    widthClass = WidthClass.COMPACT,
                    chrome = ShellChrome(showTopBar = false),
                )
            }
        }
        onNodeWithTag("top-bar").assertDoesNotExist()
        onNodeWithTag("content").assertIsDisplayed()
    }

    @Test
    fun `hiding the top bar animates it out instead of dropping it`() = runComposeUiTest {
        val chrome = mutableStateOf(ShellChrome.Default)
        setContent {
            MaterialTheme { TestScaffold(widthClass = WidthClass.COMPACT, chrome = chrome.value) }
        }
        onNodeWithTag("top-bar").assertIsDisplayed()

        mainClock.autoAdvance = false
        runOnIdle { chrome.value = ShellChrome(showTopBar = false) }
        mainClock.advanceTimeByFrame()
        mainClock.advanceTimeByFrame()
        // Mid-animation the bar is still there, shrinking.
        onNodeWithTag("top-bar").assertExists()

        mainClock.autoAdvance = true
        settle()
        onNodeWithTag("top-bar").assertDoesNotExist()
    }

    @Test
    fun `clicking a bottom bar item reports its key`() = runComposeUiTest {
        var selected: String? = null
        setContent {
            MaterialTheme {
                TestScaffold(widthClass = WidthClass.COMPACT, onSelect = { selected = it })
            }
        }
        onNodeWithText("Search").performClick()
        waitForIdle()
        assertEquals("search", selected)
    }

    @Test
    fun `clicking a rail item reports its key`() = runComposeUiTest {
        var selected: String? = null
        setContent {
            MaterialTheme {
                TestScaffold(widthClass = WidthClass.MEDIUM, onSelect = { selected = it })
            }
        }
        onNodeWithText("Profile").performClick()
        waitForIdle()
        assertEquals("profile", selected)
    }

    @Test
    fun `a selected bottom bar item is selected`() = runComposeUiTest {
        setContent {
            MaterialTheme {
                TestScaffold(widthClass = WidthClass.COMPACT, selectedKey = "search")
            }
        }
        onNodeWithText("Search").assertIsSelected()
        onNodeWithText("Home").assertIsNotSelected()
    }

    @Test
    fun `a rail-only selected key leaves every bottom bar item unselected`() = runComposeUiTest {
        setContent {
            MaterialTheme {
                TestScaffold(widthClass = WidthClass.COMPACT, selectedKey = "profile")
            }
        }
        onNodeWithText("Home").assertIsNotSelected()
        onNodeWithText("Search").assertIsNotSelected()
        onNodeWithText("Profile").assertDoesNotExist()
    }

    @Test
    fun `a bottom overlay is displayed and content reserves its height`() = runComposeUiTest {
        var inset: Dp = 0.dp
        setContent {
            MaterialTheme {
                TestScaffold(
                    widthClass = WidthClass.COMPACT,
                    bottomOverlay = { FixedOverlay() },
                    content = {
                        Text("Content", Modifier.testTag("content"))
                        InsetProbe { inset = it }
                    },
                )
            }
        }
        settle()
        onNodeWithTag(OVERLAY_TAG).assertIsDisplayed()
        assertEquals(64f, inset.value, 0.5f)
    }

    @Test
    fun `chrome hiding the bottom overlay removes it and reserves nothing`() = runComposeUiTest {
        var inset: Dp = 99.dp
        setContent {
            MaterialTheme {
                TestScaffold(
                    widthClass = WidthClass.COMPACT,
                    chrome = ShellChrome(showBottomOverlay = false),
                    bottomOverlay = { FixedOverlay() },
                    content = { InsetProbe { inset = it } },
                )
            }
        }
        settle()
        onNodeWithTag(OVERLAY_TAG).assertDoesNotExist()
        assertEquals(0f, inset.value, 0.5f)
    }

    @Test
    fun `an overlay that draws nothing reserves no height`() = runComposeUiTest {
        var inset: Dp = 99.dp
        setContent {
            MaterialTheme {
                TestScaffold(
                    widthClass = WidthClass.COMPACT,
                    bottomOverlay = {},
                    content = { InsetProbe { inset = it } },
                )
            }
        }
        settle()
        assertEquals(0f, inset.value, 0.5f)
    }

    @Test
    fun `the bottom overlay sits above the bottom bar`() = runComposeUiTest {
        setContent {
            MaterialTheme {
                TestScaffold(
                    widthClass = WidthClass.COMPACT,
                    bottomOverlay = { FixedOverlay() },
                )
            }
        }
        settle()
        val overlay = onNodeWithTag(OVERLAY_TAG).fetchSemanticsNode().boundsInRoot
        val bar = onNodeWithTag(NAV_BAR_TAG).fetchSemanticsNode().boundsInRoot
        assertTrue(
            overlay.bottom <= bar.top + 0.5f,
            "overlay bottom ${overlay.bottom} should be at or above bar top ${bar.top}",
        )
    }

    @Test
    fun `without a nav bar the bottom overlay clears the system navigation bar`() = runComposeUiTest {
        var navigationBarBottom = 0
        setContent {
            MaterialTheme {
                navigationBarBottom = WindowInsets.navigationBars.getBottom(LocalDensity.current)
                TestScaffold(
                    widthClass = WidthClass.COMPACT,
                    chrome = ShellChrome(showNavBar = false),
                    bottomOverlay = { FixedOverlay() },
                )
            }
        }
        settle()
        val overlay = onNodeWithTag(OVERLAY_TAG).fetchSemanticsNode().boundsInRoot
        val root = onRoot().fetchSemanticsNode().boundsInRoot
        assertEquals(
            root.bottom - navigationBarBottom,
            overlay.bottom,
            0.5f,
            "overlay bottom ${overlay.bottom} vs ${root.bottom - navigationBarBottom}, inset ${navigationBarBottom}px",
        )
    }

    @Test
    fun `a collapsed top bar expands again when a short window grows`() = runComposeUiTest {
        var heightPx by mutableStateOf(300)
        var scroll: TopBarScroll? = null
        setContent {
            val windowInfo = remember {
                object : WindowInfo {
                    override val isWindowFocused: Boolean = true
                    override val containerSize: IntSize get() = IntSize(400, heightPx)
                }
            }
            val topBarScroll = rememberTopBarScroll()
            scroll = topBarScroll
            CompositionLocalProvider(LocalWindowInfo provides windowInfo, LocalDensity provides Density(1f)) {
                MaterialTheme {
                    SageNavScaffold(
                        navItems = items,
                        selectedKey = "home",
                        onSelect = {},
                        widthClass = WidthClass.COMPACT,
                        chrome = ShellChrome.Default,
                        topBarScroll = topBarScroll,
                        topBarCollapse = TopBarCollapse.ShortWindowsOnly(maxHeight = 480.dp),
                        topBar = {
                            SageTopBar(
                                title = "Top bar",
                                scroll = topBarScroll,
                                leading = TopBarLeading.None,
                                modifier = Modifier.testTag("top-bar"),
                            )
                        },
                        content = {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .testTag("scrollable")
                                    .verticalScroll(rememberScrollState()),
                            ) {
                                Box(Modifier.fillMaxWidth().height(2_000.dp))
                            }
                        },
                    )
                }
            }
        }
        settle()
        val topBarScroll = requireNotNull(scroll)
        assertEquals(0f, topBarScroll.collapsedFraction, 0.01f)

        onNodeWithTag("scrollable").performTouchInput { swipeUp() }
        settle()
        assertTrue(
            topBarScroll.collapsedFraction > 0.5f,
            "bar should collapse: ${topBarScroll.collapsedFraction}",
        )

        runOnIdle { heightPx = 800 }
        settle()
        assertEquals(0f, topBarScroll.collapsedFraction, 0.01f)
    }

    private fun ComposeUiTest.showWithLabel(
        widthClass: WidthClass,
        key: String,
        label: String,
    ) {
        setContent {
            MaterialTheme {
                TestScaffold(
                    widthClass = widthClass,
                    navItems = listOf(
                        ShellNavItem(key, label, icon = { NavIconBox() }),
                    ),
                )
            }
        }
        waitForIdle()
    }

    private fun assertLabelRejected(widthClass: WidthClass, label: String) {
        val key = "rejected"
        val failure = assertFailsWith<Throwable> {
            runComposeUiTest { showWithLabel(widthClass, key, label) }
        }
        val causes = generateSequence(failure) { it.cause }.toList()
        val rejection = causes.filterIsInstance<IllegalArgumentException>().firstOrNull { error ->
            val message = error.message.orEmpty()
            message.contains(key) && message.contains(label) && message.contains("10")
        }
        assertNotNull(rejection, "expected a label rejection naming '$key', '$label' and 10: $causes")
    }

    @Test
    fun `an 11 character label throws in the rail`() {
        assertLabelRejected(WidthClass.MEDIUM, "Abcdefghijk")
    }

    @Test
    fun `a two word label throws in the rail`() {
        assertLabelRejected(WidthClass.MEDIUM, "Two words")
    }

    @Test
    fun `an 11 character label throws in the bottom bar`() {
        assertLabelRejected(WidthClass.COMPACT, "Abcdefghijk")
    }

    @Test
    fun `a two word label throws in the bottom bar`() {
        assertLabelRejected(WidthClass.COMPACT, "Two words")
    }

    @Test
    fun `a blank label throws in the rail`() {
        assertLabelRejected(WidthClass.MEDIUM, " ")
    }

    @Test
    fun `a 10 character label is fine in the rail`() = runComposeUiTest {
        showWithLabel(WidthClass.MEDIUM, "long", "Abcdefghij")
        onNodeWithText("Abcdefghij").assertIsDisplayed()
    }

    @Test
    fun `a 10 character label is fine in the bottom bar`() = runComposeUiTest {
        showWithLabel(WidthClass.COMPACT, "long", "Abcdefghij")
        onNodeWithText("Abcdefghij").assertIsDisplayed()
    }

    @Test
    fun `a long label is not checked while the nav bar is hidden`() = runComposeUiTest {
        setContent {
            MaterialTheme {
                TestScaffold(
                    widthClass = WidthClass.COMPACT,
                    navItems = listOf(
                        ShellNavItem("long", "A very long label", icon = { NavIconBox() }),
                    ),
                    chrome = ShellChrome(showNavBar = false),
                )
            }
        }
        onNodeWithTag(NAV_BAR_TAG).assertDoesNotExist()
        onNodeWithText("Content").assertIsDisplayed()
    }

    @Test
    fun `a long rail-only label is not checked in a compact bottom bar`() = runComposeUiTest {
        setContent {
            MaterialTheme {
                TestScaffold(
                    widthClass = WidthClass.COMPACT,
                    navItems = listOf(
                        ShellNavItem("home", "Home", icon = { NavIconBox() }),
                        ShellNavItem(
                            "profile",
                            "A very long label",
                            icon = { NavIconBox() },
                            placement = ShellNavPlacement.RailOnly,
                        ),
                    ),
                )
            }
        }
        onNodeWithTag(NAV_BAR_TAG).assertExists()
        onNodeWithText("Home").assertIsDisplayed()
        onNodeWithText("A very long label").assertDoesNotExist()
    }

    private fun ComposeUiTest.assertLabelsOnOneLine(
        labels: List<String>,
        itemWidth: Float,
        barWidth: Float,
    ) {
        for (label in labels) {
            val node = onNodeWithText(label, useUnmergedTree = true).fetchSemanticsNode()
            val results = mutableListOf<TextLayoutResult>()
            val action = checkNotNull(
                node.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action,
            ) { "no text layout result for '$label'" }
            assertTrue(action(results), "text layout failed for '$label'")
            val layout = results.single()
            val detail = "'$label' layout=${layout.size} maxW=${layout.layoutInput.constraints.maxWidth} " +
                "bounds=${node.boundsInRoot} bar=$barWidth item=$itemWidth"
            assertEquals(1, layout.lineCount, "$detail lines=${layout.lineCount}")
            assertTrue(
                node.boundsInRoot.left >= 0f && node.boundsInRoot.right <= barWidth + 1f,
                "$detail outside the bar",
            )
            assertTrue(node.boundsInRoot.width <= itemWidth + 1f, "$detail too wide")
        }
    }

    @Test
    fun `9 and 10 letter labels stay on one line in a 360 dp bottom bar with 4 items`() =
        runComposeUiTest {
            var labels by mutableStateOf(
                listOf("Schedules", "Metronome", "Favorites", "Statistics"),
            )
            assertTrue(labels.all { it.length == 9 || it.length == 10 })
            setContent {
                val current = LocalDensity.current
                CompositionLocalProvider(LocalDensity provides Density(current.density, fontScale = 1f)) {
                    MaterialTheme {
                        Box(Modifier.size(360.dp, 640.dp)) {
                            TestScaffold(
                                widthClass = WidthClass.COMPACT,
                                navItems = labels.mapIndexed { index, label ->
                                    ShellNavItem("tab$index", label, icon = { NavIconBox() })
                                },
                            )
                        }
                    }
                }
            }
            waitForIdle()
            val itemWidth = 90f * density.density
            val barWidth = onNodeWithTag(NAV_BAR_TAG).fetchSemanticsNode().boundsInRoot.width
            assertEquals(360f * density.density, barWidth, 1f, "bar width")
            assertLabelsOnOneLine(labels, itemWidth, barWidth)

            runOnIdle { labels = listOf("Components", "Schedules", "Metronome", "Favorites") }
            waitForIdle()
            assertLabelsOnOneLine(labels, itemWidth, barWidth)
        }

    private fun ComposeUiTest.showRailLabels(labels: List<String>, fontScale: Float) {
        setContent {
            val current = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(current.density, fontScale = fontScale)) {
                MaterialTheme {
                    Box(Modifier.size(360.dp, 640.dp)) {
                        TestScaffold(
                            widthClass = WidthClass.MEDIUM,
                            navItems = labels.map { label ->
                                val key = label.lowercase()
                                ShellNavItem(
                                    key = key,
                                    label = label,
                                    icon = { Box(Modifier.size(24.dp).testTag("icon-$key")) },
                                )
                            },
                        )
                    }
                }
            }
        }
        waitForIdle()
    }

    private fun ComposeUiTest.assertRailLabelsPadded(labels: List<String>) {
        val rail = onNodeWithTag(NAV_RAIL_TAG).fetchSemanticsNode().boundsInRoot
        val requiredGap = 3f * density.density
        for (label in labels) {
            val key = label.lowercase()
            val text = onNodeWithText(label, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
            val icon = onNodeWithTag("icon-$key", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
            val gap = text.left - rail.left
            assertTrue(
                gap >= requiredGap - 0.01f,
                "'$label' starts ${gap}px from the rail start; expected at least ${requiredGap}px",
            )
            val textCentre = (text.left + text.right) / 2f
            val iconCentre = (icon.left + icon.right) / 2f
            assertTrue(
                abs(textCentre - iconCentre) <= 1f,
                "'$label' centre $textCentre is not under icon centre $iconCentre",
            )
        }
    }

    @Test
    fun `a 9 letter rail label keeps 3 dp from the start edge at 200 percent`() = runComposeUiTest {
        showRailLabels(listOf("Metronome", "Schedules"), fontScale = 2f)
        assertRailLabelsPadded(listOf("Metronome", "Schedules"))
    }

    @Test
    fun `a 10 letter rail label keeps 3 dp from the start edge at 200 percent`() = runComposeUiTest {
        showRailLabels(listOf("Components", "Statistics"), fontScale = 2f)
        assertRailLabelsPadded(listOf("Components", "Statistics"))
    }

    private fun ComposeUiTest.relativeLabelBounds(label: String, railTag: String): Rect {
        val rail = onNodeWithTag(railTag).fetchSemanticsNode().boundsInRoot
        val bounds = onNode(
            hasText(label) and hasAnyAncestor(hasTestTag(railTag)),
            useUnmergedTree = true,
        ).fetchSemanticsNode().boundsInRoot
        return Rect(
            bounds.left - rail.left,
            bounds.top - rail.top,
            bounds.right - rail.left,
            bounds.bottom - rail.top,
        )
    }

    @Test
    fun `rail width and label positions match a plain Material rail at 100 percent`() = runComposeUiTest {
        val labels = listOf("Metronome", "Overrides", "Schedules")
        val railItems = labels.map { label ->
            ShellNavItem(
                key = label.lowercase(),
                label = label,
                icon = { NavIconBox() },
            )
        }
        val selectedKey = railItems.first().key
        setContent {
            val current = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(current.density, fontScale = 1f)) {
                MaterialTheme {
                    Row {
                        Box(Modifier.size(360.dp, 640.dp)) {
                            TestScaffold(
                                widthClass = WidthClass.MEDIUM,
                                navItems = railItems,
                                selectedKey = selectedKey,
                            )
                        }
                        Box(Modifier.size(360.dp, 640.dp)) {
                            NavigationRail(
                                modifier = Modifier.testTag(PLAIN_RAIL_TAG),
                                windowInsets = steadyBarInsets().only(railInsetSides),
                            ) {
                                railItems.forEach { item ->
                                    NavigationRailItem(
                                        selected = item.key == selectedKey,
                                        onClick = {},
                                        icon = { item.icon() },
                                        label = { Text(item.label) },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
        waitForIdle()
        val sageRail = onNodeWithTag(NAV_RAIL_TAG).fetchSemanticsNode().boundsInRoot
        val plainRail = onNodeWithTag(PLAIN_RAIL_TAG).fetchSemanticsNode().boundsInRoot
        assertEquals(plainRail.width, sageRail.width, 0.5f, "rail width")
        for (label in labels) {
            val sage = relativeLabelBounds(label, NAV_RAIL_TAG)
            val plain = relativeLabelBounds(label, PLAIN_RAIL_TAG)
            assertEquals(plain.left, sage.left, 0.5f, "$label left")
            assertEquals(plain.top, sage.top, 0.5f, "$label top")
            assertEquals(plain.right, sage.right, 0.5f, "$label right")
            assertEquals(plain.bottom, sage.bottom, 0.5f, "$label bottom")
        }
    }
}

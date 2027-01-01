package net.sigmabeta.sage.ui.list

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.collections.immutable.toImmutableList
import net.sigmabeta.sage.appcomm.ActionSink
import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.components.ListModel
import net.sigmabeta.sage.list.ColumnType
import net.sigmabeta.sage.list.ListScrollRequest
import net.sigmabeta.sage.list.ListStateActual
import net.sigmabeta.sage.list.PaginationType
import net.sigmabeta.sage.logging.BluntHatchet
import net.sigmabeta.sage.logging.Hatchet
import net.sigmabeta.sage.testing.uitest.SageUiTest
import net.sigmabeta.sage.testing.uitest.runSageUiTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * An `onlyIfHidden` request moves a row that the viewport cuts off by the shortest distance that shows it
 * whole. Rows are 40 px in a 768 px high window with 16 px of padding above the first and below the last,
 * at a density of one; a regular grid adds 8 px between its lines.
 *
 * Every case runs in both kinds of UI test. The second-generation one queues what a layout resumes, as an
 * app's dispatcher does; `runSageUiTest` runs it at once, in the middle of the measure.
 */
@OptIn(ExperimentalTestApi::class)
class ScrollToCutOffRowTest {
    private class Row(override val dataId: Long) : ListModel() {
        override val columns = 1
    }

    private object NoSink : ActionSink {
        override fun sendAction(action: SageAction) = Unit
    }

    /** A screen layout, and a cell of it that the bottom edge cuts off when it rests at its top. */
    private enum class Layout(val columnType: ColumnType, val cutOff: Long) {
        LIST(ColumnType.One, cutOff = 18),
        GRID(ColumnType.Regular(200), cutOff = 30),
        STAGGERED(ColumnType.Staggered(200, allowHorizScroller = false), cutOff = 36),
    }

    /** Hosts a [Screen] in the shared harness. */
    private class Scene(val test: ComposeUiTest) : SageUiTest(test) {
        override val hatchet: Hatchet = BluntHatchet()
        var content by mutableStateOf<@Composable () -> Unit>({})

        @Composable
        override fun Content() = content()
    }

    private inner class Screen(
        val test: ComposeUiTest,
        val layout: Layout,
        private val setContent: (@Composable () -> Unit) -> Unit,
    ) {
        var items by mutableStateOf<List<ListModel>>(rows(0, 100))
        var request by mutableStateOf<ListScrollRequest?>(null)
        var bottomInset by mutableStateOf(0.dp)
        var paginationType: PaginationType = PaginationType.None
        var position: ListScrollPosition? = null
        var heightOf: (Long) -> Dp = { 40.dp }
        val handled = mutableListOf<ListScrollRequest>()

        fun render() {
            setContent {
                CompositionLocalProvider(
                    LocalListBottomInset provides bottomInset,
                    LocalDensity provides Density(1f),
                ) {
                    Box(Modifier.width(400.dp).height(768.dp)) { Content() }
                }
            }
            test.waitForIdle()
        }

        @Composable
        private fun Content() {
            val state = ListStateActual(
                columnType = layout.columnType,
                listItems = items.toImmutableList(),
                paginationType = paginationType,
            )
            val modifier = Modifier.testTag(SCREEN)
            if (layout == Layout.LIST) {
                ListScreen(
                    state = state,
                    actionSink = NoSink,
                    showDebug = false,
                    sideMargin = 0.dp,
                    modifier = modifier,
                    scrollRequest = request,
                    onScrollRequestHandled = ::handle,
                    scrollPosition = position,
                ) { model, _, _, rowModifier, _ -> Cell(model, rowModifier) }
            } else {
                GridScreen(
                    state = state,
                    actionSink = NoSink,
                    showDebug = false,
                    numberOfColumns = 2,
                    staggered = layout == Layout.STAGGERED,
                    allowHorizScroller = false,
                    sideMargin = 0.dp,
                    modifier = modifier,
                    scrollRequest = request,
                    onScrollRequestHandled = ::handle,
                    scrollPosition = position,
                ) { model, _, _, rowModifier, _ -> Cell(model, rowModifier) }
            }
        }

        @Composable
        private fun Cell(model: ListModel, modifier: Modifier) {
            Box(
                modifier
                    .fillMaxWidth()
                    .height(heightOf(model.dataId))
                    .testTag("row-${model.dataId}")
                    .clickable {},
            )
        }

        private fun handle(done: ListScrollRequest) {
            handled += done
            request = null
        }

        fun send(id: Long, focus: Boolean = false) {
            val sent = ListScrollRequest(dataId = id, onlyIfHidden = true, focus = focus)
            test.runOnIdle { request = sent }
            test.waitForIdle()
            assertEquals(sent, handled.last(), "$layout: the request was handled")
        }

        /** Sends a request for [id] and returns each place its top had, frame by frame. */
        fun topsWhileFocusing(id: Long): List<Float> {
            test.mainClock.autoAdvance = false
            request = ListScrollRequest(dataId = id, onlyIfHidden = true, focus = true)
            val tops = mutableListOf(top(id))
            repeat(FRAMES) {
                test.mainClock.advanceTimeByFrame()
                tops += top(id)
            }
            test.mainClock.autoAdvance = true
            test.waitForIdle()
            test.onNodeWithTag("row-$id").assertIsFocused()
            tops += top(id)
            return tops.distinct()
        }

        fun top(id: Long): Float = test.onNodeWithTag("row-$id").fetchSemanticsNode().positionInRoot.y

        fun bottom(id: Long): Float = top(id) + test.onNodeWithTag("row-$id").fetchSemanticsNode().size.height
    }

    private fun rows(from: Long, count: Int): List<ListModel> = (from until from + count).map { Row(it) }

    private fun forEachLayout(
        layouts: List<Layout> = Layout.entries,
        test: ComposeUiTest.(screen: Screen) -> Unit,
    ) = layouts.forEach { layout ->
        runComposeUiTest { test(Screen(this, layout, ::setContent)) }
        runSageUiTest(create = ::Scene) {
            this.test.test(Screen(this.test, layout) { content = it })
        }
    }

    @Test
    fun `a row cut off at the bottom moves up until it is whole`() = forEachLayout { screen ->
        screen.render()
        val cutOff = screen.layout.cutOff
        val before = screen.top(cutOff)
        assertTrue(before < CONTENT_END && before + 40 > CONTENT_END, "${screen.layout}: the row is cut off")
        val neighbour = screen.top(cutOff - 4)

        screen.send(cutOff)

        assertEquals(CONTENT_END, screen.bottom(cutOff), "${screen.layout}: whole at the bottom edge")
        assertEquals(neighbour + (screen.top(cutOff) - before), screen.top(cutOff - 4), "the rest moved along")
    }

    @Test
    fun `a row cut off at the top moves down until it is whole`() = forEachLayout { screen ->
        screen.render()
        onNodeWithTag(SCREEN).performScrollToIndex(10)
        waitForIdle()
        val cutOff = if (screen.layout == Layout.LIST) 9L else 8L
        assertTrue(screen.top(cutOff) < 0, "${screen.layout}: the row is cut off")

        screen.send(cutOff)

        assertEquals(CONTENT_START, screen.top(cutOff), "${screen.layout}: whole at the top edge")
    }

    @Test
    fun `a row under the bottom padding moves above it`() = forEachLayout { screen ->
        screen.bottomInset = 120.dp
        screen.render()
        // Wholly inside the window, and wholly under the padding.
        val covered = when (screen.layout) {
            Layout.LIST -> 16L
            Layout.GRID -> 26L
            Layout.STAGGERED -> 32L
        }
        assertTrue(screen.top(covered) >= CONTENT_END - 120 && screen.bottom(covered) <= 768)

        screen.send(covered)

        assertEquals(CONTENT_END - 120, screen.bottom(covered), "${screen.layout}: above the padding")
    }

    @Test
    fun `a row taller than the viewport goes to its top`() = forEachLayout { screen ->
        screen.heightOf = { if (it == 8L) 1_000.dp else 40.dp }
        screen.render()
        assertTrue(screen.top(8) > CONTENT_START)

        screen.send(8)

        assertEquals(CONTENT_START, screen.top(8), "${screen.layout}: its top is at the top")
        screen.send(8)
        assertEquals(CONTENT_START, screen.top(8), "${screen.layout}: and stays there")
    }

    @Test
    fun `a row cut off when the screen is first shown moves until it is whole`() = forEachLayout { screen ->
        val cutOff = screen.layout.cutOff
        screen.request = ListScrollRequest(dataId = cutOff, onlyIfHidden = true, focus = true)
        screen.render()

        assertEquals(CONTENT_END, screen.bottom(cutOff), "${screen.layout}")
        onNodeWithTag("row-$cutOff").assertIsFocused()
        assertEquals(1, screen.handled.size, "${screen.layout}: handled once")
    }

    @Test
    fun `a row that arrives cut off moves until it is whole`() = forEachLayout { screen ->
        val cutOff = screen.layout.cutOff
        screen.items = rows(500, 5)
        screen.request = ListScrollRequest(dataId = cutOff, onlyIfHidden = true, focus = true)
        screen.render()
        assertTrue(screen.handled.isEmpty(), "${screen.layout}: the row is not there yet")

        runOnIdle { screen.items = rows(0, 100) }
        waitForIdle()

        assertEquals(CONTENT_END, screen.bottom(cutOff), "${screen.layout}")
        onNodeWithTag("row-$cutOff").assertIsFocused()
        assertEquals(1, screen.handled.size, "${screen.layout}: handled once")
    }

    @Test
    fun `the last row moves until it is whole at the end of the content`() = forEachLayout { screen ->
        screen.render()
        val nearEnd = when (screen.layout) {
            Layout.LIST -> 81
            Layout.GRID -> 68
            Layout.STAGGERED -> 62
        }
        onNodeWithTag(SCREEN).performScrollToIndex(nearEnd)
        waitForIdle()
        assertTrue(screen.bottom(99) > CONTENT_END, "${screen.layout}: the last row is cut off")

        screen.send(99)

        assertEquals(CONTENT_END, screen.bottom(99), "${screen.layout}")
    }

    @Test
    fun `a held position shown with a cut-off row takes the place the request chose`() =
        forEachLayout(listOf(Layout.LIST, Layout.GRID)) { screen ->
            val position = ListScrollPosition(20, 10)
            screen.position = position
            val cutOff = if (screen.layout == Layout.LIST) 38L else 50L
            screen.request = ListScrollRequest(dataId = cutOff, onlyIfHidden = true)
            screen.render()

            assertEquals(CONTENT_END, screen.bottom(cutOff), "${screen.layout}")
            val first = position.firstVisibleItemIndex.toLong()
            assertEquals(CONTENT_START - position.firstVisibleItemScrollOffset, screen.top(first))
        }

    @Test
    fun `uneven columns of a staggered grid move together`() = forEachLayout(listOf(Layout.STAGGERED)) { screen ->
        screen.heightOf = { (40L + it % 3L * 30L).toInt().dp }
        screen.render()
        val shown = (0L until 40L).filter { id ->
            onAllNodesWithTag("row-$id").fetchSemanticsNodes().isNotEmpty()
        }
        val cutOff = shown.first { screen.bottom(it) > CONTENT_END }
        val before = shown.associateWith { screen.top(it) }
        val distance = screen.bottom(cutOff) - CONTENT_END

        screen.send(cutOff)

        shown.filter { before.getValue(it) > 200 }.forEach { id ->
            assertEquals(before.getValue(id) - distance, screen.top(id), "cell $id")
        }
    }

    @Test
    fun `a focused row cut off at the bottom moves once`() = forEachLayout { screen ->
        screen.render()
        val cutOff = screen.layout.cutOff

        val tops = screen.topsWhileFocusing(cutOff)

        assertEquals(listOf(tops.first(), CONTENT_END - 40), tops, "${screen.layout}")
    }

    @Test
    fun `a focused row cut off at the top moves once`() = forEachLayout { screen ->
        screen.render()
        onNodeWithTag(SCREEN).performScrollToIndex(10)
        waitForIdle()

        val tops = screen.topsWhileFocusing(if (screen.layout == Layout.LIST) 9 else 8)

        assertEquals(listOf(tops.first(), CONTENT_START), tops, "${screen.layout}")
    }

    @Test
    fun `a focused row taller than the viewport moves once`() = forEachLayout { screen ->
        screen.heightOf = { if (it == 8L) 1_000.dp else 40.dp }
        screen.render()

        val tops = screen.topsWhileFocusing(8)

        assertEquals(listOf(tops.first(), CONTENT_START), tops, "${screen.layout}")
    }

    @Test
    fun `a held position follows the move and keeps it`() = forEachLayout(listOf(Layout.LIST, Layout.GRID)) { screen ->
        val position = ListScrollPosition(20, 10)
        screen.position = position
        screen.render()
        val cutOff = (20L until 60L).first { screen.bottom(it) > CONTENT_END }

        screen.send(cutOff, focus = true)
        assertEquals(CONTENT_END, screen.bottom(cutOff), "${screen.layout}")
        val place = position.firstVisibleItemIndex to position.firstVisibleItemScrollOffset
        val first = place.first.toLong()
        assertEquals(CONTENT_START - place.second, screen.top(first), "${screen.layout}: the holder has the place")

        runOnIdle { screen.items = rows(0, 101) }
        waitForIdle()
        assertEquals(CONTENT_END, screen.bottom(cutOff), "${screen.layout}: changed rows leave it there")
    }

    @Test
    fun `a page landing above leaves the moved row in place`() =
        forEachLayout(listOf(Layout.LIST, Layout.GRID)) { screen ->
            screen.items = rows(20, 50)
            screen.paginationType = PaginationType.Standard(pageSize = 20)
            screen.render()
            val cutOff = 20 + screen.layout.cutOff

            screen.send(cutOff)
            runOnIdle { screen.items = rows(0, 70) }
            waitForIdle()

            assertEquals(CONTENT_END, screen.bottom(cutOff), "${screen.layout}")
        }

    private companion object {
        const val SCREEN = "screen"
        const val FRAMES = 40
        const val CONTENT_START = 16f
        const val CONTENT_END = 752f
    }
}

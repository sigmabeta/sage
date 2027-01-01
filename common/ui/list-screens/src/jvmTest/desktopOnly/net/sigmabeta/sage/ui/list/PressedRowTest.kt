package net.sigmabeta.sage.ui.list

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.test.withKeyDown
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.collections.immutable.toImmutableList
import net.sigmabeta.sage.appcomm.ActionSink
import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.components.CodeBlockListModel
import net.sigmabeta.sage.components.HorizontalScrollerListModel
import net.sigmabeta.sage.components.ListModel
import net.sigmabeta.sage.components.TextFieldListModel
import net.sigmabeta.sage.list.ColumnType
import net.sigmabeta.sage.list.ListScrollRequest
import net.sigmabeta.sage.list.ListStateActual
import net.sigmabeta.sage.ui.MapStringProvider
import net.sigmabeta.sage.ui.SageComponentStrings
import net.sigmabeta.sage.ui.composables.CodeBlockListItem
import net.sigmabeta.sage.ui.composables.HorizontalScroller
import net.sigmabeta.sage.ui.composables.ProvideSageRenderers
import net.sigmabeta.sage.ui.composables.SageRenderers
import net.sigmabeta.sage.ui.composables.TextFieldListItem
import net.sigmabeta.sage.ui.composables.staysWhenPressed
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * A press on a row that the window cuts off gives it the focus and leaves the list where it is, while
 * everything else that shows a row still scrolls. Rows are 250 px in a 400 px window, at a density of one.
 * The input is real: a click through semantics does not take the focus.
 */
@OptIn(ExperimentalTestApi::class)
class PressedRowTest {
    private class Row(override val dataId: Long) : ListModel() {
        override val columns = 1
    }

    /** A screen layout, and a cell of it that the bottom edge cuts off when it rests at its top. */
    private enum class Layout(val columnType: ColumnType, val cutOff: Long) {
        LIST(ColumnType.One, cutOff = 1),
        GRID(ColumnType.Regular(200), cutOff = 2),
        STAGGERED(ColumnType.Staggered(200, allowHorizScroller = false), cutOff = 2),
        REORDERABLE(ColumnType.One, cutOff = 1),
    }

    private enum class Input { MOUSE, TOUCH }

    private inner class Screen(val test: ComposeUiTest, val layout: Layout) {
        var items: List<ListModel> = List(COUNT) { Row(it.toLong()) }
        var windowHeight by mutableStateOf(WINDOW.dp)
        var request by mutableStateOf<ListScrollRequest?>(null)
        var rowHeight: Dp = 250.dp
        var onClick: (Long) -> Unit = {}
        val requesters = List(COUNT) { FocusRequester() }
        lateinit var focusManager: FocusManager

        /** What a row shows in place of a plain clickable box. */
        var special: Map<Long, @Composable (Modifier) -> Unit> = emptyMap()

        fun render() {
            test.setContent {
                focusManager = LocalFocusManager.current
                CompositionLocalProvider(LocalDensity provides Density(1f)) {
                    MaterialTheme {
                        ProvideSageRenderers(STRINGS, tiles) {
                            Box(Modifier.width(WINDOW.dp).height(windowHeight)) { Content() }
                        }
                    }
                }
            }
            test.waitForIdle()
        }

        @Composable
        private fun Content() {
            val state = ListStateActual(columnType = layout.columnType, listItems = items.toImmutableList())
            val handled: (ListScrollRequest) -> Unit = { request = null }
            when (layout) {
                Layout.LIST -> ListScreen(
                    state = state,
                    actionSink = NoSink,
                    showDebug = false,
                    sideMargin = 0.dp,
                    modifier = Modifier,
                    scrollRequest = request,
                    onScrollRequestHandled = handled,
                ) { model, _, _, modifier, _ -> Cell(model, modifier) }

                Layout.REORDERABLE -> ReorderableScreen(
                    state = state,
                    actionSink = NoSink,
                    showDebug = false,
                    sideMargin = 0.dp,
                    modifier = Modifier,
                ) { model, _, _, _, _, modifier, _ -> Cell(model, modifier) }

                else -> GridScreen(
                    state = state,
                    actionSink = NoSink,
                    showDebug = false,
                    numberOfColumns = 2,
                    staggered = layout == Layout.STAGGERED,
                    allowHorizScroller = false,
                    sideMargin = 0.dp,
                    modifier = Modifier,
                    scrollRequest = request,
                    onScrollRequestHandled = handled,
                ) { model, _, _, modifier, _ -> Cell(model, modifier) }
            }
        }

        @Composable
        private fun Cell(model: ListModel, modifier: Modifier) {
            val id = model.dataId
            val content = special[id]
            if (content != null) {
                content(modifier)
            } else {
                Box(
                    modifier
                        .testTag("row-$id")
                        .focusRequester(requesters[id.toInt()])
                        .fillMaxWidth()
                        .height(rowHeight)
                        .clickable { onClick(id) },
                )
            }
        }

        fun press(tag: String, input: Input, at: Offset = Offset(20f, 20f)) {
            when (input) {
                Input.MOUSE -> test.onNodeWithTag(tag).performMouseInput { click(at) }
                Input.TOUCH -> test.onNodeWithTag(tag).performTouchInput { click(at) }
            }
            test.waitForIdle()
        }

        fun key(key: Key, shift: Boolean = false) {
            test.onRoot().performKeyInput {
                if (shift) withKeyDown(Key.ShiftLeft) { pressKey(key) } else pressKey(key)
            }
            test.waitForIdle()
        }

        fun place(tag: String): Offset = test.onNodeWithTag(tag).fetchSemanticsNode().positionInRoot

        fun assertCutOff(tag: String) {
            val bottom = place(tag).y + test.onNodeWithTag(tag).fetchSemanticsNode().size.height
            assertTrue(place(tag).y < WINDOW && bottom > WINDOW, "$layout: $tag is cut off, ending at $bottom")
        }

        fun assertWhole(tag: String, window: Float = WINDOW, message: String = "") {
            val bottom = place(tag).y + test.onNodeWithTag(tag).fetchSemanticsNode().size.height
            assertTrue(
                place(tag).y >= 0f && bottom <= window,
                "$layout $message: $tag is whole, but it lies from ${place(tag).y} to $bottom",
            )
        }
    }

    private object NoSink : ActionSink {
        override fun sendAction(action: SageAction) = Unit
    }

    private val tiles = SageRenderers(
        contentFor = { model ->
            if (model is Row) {
                { _, _, _, modifier, _ ->
                    // The modifier already carries the model type's tag, so the tile's own goes inside.
                    Box(modifier) { Box(Modifier.size(150.dp, 250.dp).testTag("tile-${model.dataId}").clickable {}) }
                }
            } else {
                null
            }
        },
    )

    private fun screenTest(
        layout: Layout = Layout.LIST,
        setUp: Screen.() -> Unit = {},
        test: ComposeUiTest.(Screen) -> Unit,
    ) = runComposeUiTest {
        val screen = Screen(this, layout).apply(setUp)
        screen.render()
        test(screen)
    }

    private fun forEachLayout(test: ComposeUiTest.(Screen, Input) -> Unit) = Layout.entries.forEach { layout ->
        Input.entries.forEach { input -> screenTest(layout) { test(it, input) } }
    }

    // A press leaves the list where it is.

    private fun pressedRowStays(layout: Layout, input: Input) = screenTest(layout) { screen ->
        val tag = "row-${layout.cutOff}"
        screen.assertCutOff(tag)
        val before = screen.place(tag)

        screen.press(tag, input)

        assertEquals(before, screen.place(tag), "$layout: a $input press")
        onNodeWithTag(tag).assertIsFocused()
    }

    @Test
    fun `a pressed row of a list stays`() = Input.entries.forEach { pressedRowStays(Layout.LIST, it) }

    @Test
    fun `a pressed cell of a grid stays`() = Input.entries.forEach { pressedRowStays(Layout.GRID, it) }

    @Test
    fun `a pressed cell of a staggered grid stays`() =
        Input.entries.forEach { pressedRowStays(Layout.STAGGERED, it) }

    @Test
    fun `a pressed row of a reorderable list stays`() =
        Input.entries.forEach { pressedRowStays(Layout.REORDERABLE, it) }

    private fun Screen.putShelfIn(row: Long) {
        val shelf = HorizontalScrollerListModel(row, List(COUNT) { Row(it.toLong()) }.toImmutableList())
        special = mapOf(row to { modifier -> HorizontalScroller(shelf, NoSink, false, modifier, PaddingValues()) })
    }

    @Test
    fun `a pressed tile moves neither its shelf nor the list`() = Input.entries.forEach { input ->
        screenTest(setUp = { putShelfIn(1) }) { screen ->
            val before = screen.place("tile-2")
            assertTrue(before.x < WINDOW && before.x + 150 > WINDOW, "the tile is cut off at the side")
            screen.assertCutOff("tile-2")

            screen.press("tile-2", input)

            assertEquals(before, screen.place("tile-2"), "a $input press")
            onNodeWithTag("tile-2").assertIsFocused()
        }
    }

    @Test
    fun `a pressed tile of a shelf outside any list stays`() = Input.entries.forEach { input ->
        runComposeUiTest {
            val shelf = HorizontalScrollerListModel(0, List(COUNT) { Row(it.toLong()) }.toImmutableList())
            setContent {
                CompositionLocalProvider(LocalDensity provides Density(1f)) {
                    MaterialTheme {
                        ProvideSageRenderers(STRINGS, tiles) {
                            Box(Modifier.width(WINDOW.dp)) {
                                HorizontalScroller(shelf, NoSink, false, Modifier, PaddingValues())
                            }
                        }
                    }
                }
            }
            fun left() = onNodeWithTag("tile-2").fetchSemanticsNode().positionInRoot.x
            val before = left()
            when (input) {
                Input.MOUSE -> onNodeWithTag("tile-2").performMouseInput { click(Offset(20f, 20f)) }
                Input.TOUCH -> onNodeWithTag("tile-2").performTouchInput { click(Offset(20f, 20f)) }
            }
            waitForIdle()
            assertEquals(before, left(), "a $input press")
            onNodeWithTag("tile-2").assertIsFocused()
        }
    }

    /** A row whose content scrolls sideways by itself, with a clickable tagged "inner" wider than the window. */
    private val rowWithItsOwnScroller: @Composable (Modifier) -> Unit = { modifier ->
        Box(modifier.horizontalScroll(rememberScrollState()).staysWhenPressed()) {
            Box(Modifier.testTag("inner").size(600.dp, 250.dp).clickable {})
        }
    }

    @Test
    fun `a pressed item in a row's own scroller leaves the list where it is`() = Input.entries.forEach { input ->
        screenTest(setUp = { special = mapOf(1L to rowWithItsOwnScroller) }) { screen ->
            screen.assertCutOff("inner")
            val before = screen.place("inner")

            screen.press("inner", input)

            assertEquals(before, screen.place("inner"), "a $input press")
            onNodeWithTag("inner").assertIsFocused()
        }
    }

    @Test
    fun `a long press leaves the list where it is`() = forEachLayout { screen, input ->
        val tag = "row-${screen.layout.cutOff}"
        val before = screen.place(tag)
        when (input) {
            Input.MOUSE -> onNodeWithTag(tag).performMouseInput {
                moveTo(Offset(20f, 20f))
                press()
            }

            Input.TOUCH -> onNodeWithTag(tag).performTouchInput { down(Offset(20f, 20f)) }
        }
        mainClock.advanceTimeBy(HOLD_MILLIS)
        assertEquals(before, screen.place(tag), "${screen.layout}: $input held")
        when (input) {
            Input.MOUSE -> onNodeWithTag(tag).performMouseInput { release() }
            Input.TOUCH -> onNodeWithTag(tag).performTouchInput { up() }
        }
        waitForIdle()
        assertEquals(before, screen.place(tag), "${screen.layout}: $input let go")
    }

    @Test
    fun `a press that turns into a drag moves the list by the drag alone`() = screenTest { screen ->
        val before = screen.place("row-1").y
        onNodeWithTag("row-1").performTouchInput {
            down(Offset(20f, 100f))
            moveBy(Offset(0f, -40f))
        }
        waitForIdle()
        val dragged = screen.place("row-1").y
        assertTrue(dragged in before - 40f..<before, "the drag moved the row from $before to $dragged")
        onNodeWithTag("row-1").performTouchInput {
            advanceEventTime(HOLD_MILLIS)
            up()
        }
        waitForIdle()
        assertEquals(dragged, screen.place("row-1").y, "nothing moved it on")
    }

    @Test
    fun `a pressed button inside a row leaves the list where it is`() = Input.entries.forEach { input ->
        val row: @Composable (Modifier) -> Unit = { modifier ->
            Box(modifier.fillMaxWidth().height(250.dp).clickable {}) {
                Box(Modifier.testTag("button").align(Alignment.TopEnd).size(150.dp).clickable {})
            }
        }
        screenTest(setUp = { special = mapOf(1L to row) }) { screen ->
            screen.assertCutOff("button")
            val before = screen.place("button")

            screen.press("button", input)

            assertEquals(before, screen.place("button"), "a $input press")
            onNodeWithTag("button").assertIsFocused()
        }
    }

    @Test
    fun `pressing the row that has the focus leaves the list where it is`() = forEachLayout { screen, input ->
        val tag = "row-${screen.layout.cutOff}"
        val before = screen.place(tag)
        repeat(3) { screen.press(tag, input) }
        assertEquals(before, screen.place(tag), "${screen.layout}: $input")
    }

    @Test
    fun `pressing text that can be selected leaves the list where it is`() = Input.entries.forEach { input ->
        val block = CodeBlockListModel(dataId = 1, label = "", text = List(12) { "line $it" }.joinToString("\n"))
        val row: @Composable (Modifier) -> Unit = { CodeBlockListItem(block, it.testTag("block"), PaddingValues()) }
        screenTest(setUp = { special = mapOf(1L to row) }) { screen ->
            screen.assertCutOff("block")
            val before = screen.place("block")

            screen.press("block", input, at = Offset(40f, 60f))

            assertEquals(before, screen.place("block"), "a $input press")
        }
    }

    @Test
    fun `a touch just beside a low row still clicks it`() = listOf(Layout.LIST, Layout.REORDERABLE).forEach { layout ->
        var clicks = 0
        val plain: @Composable (Modifier) -> Unit = { Box(it.testTag("plain").fillMaxWidth().height(100.dp)) }
        val low: @Composable (Modifier) -> Unit = { modifier ->
            Box(modifier.testTag("low").fillMaxWidth().height(20.dp).clickable { clicks++ })
        }
        screenTest(layout, setUp = { special = mapOf(0L to plain, layout.cutOff to low) }) { screen ->
            onNodeWithTag("low").performTouchInput { click(Offset(20f, -4f)) }
            waitForIdle()
            assertEquals(1, clicks, "$layout: the touch lands in the low row's touch area")
        }
    }

    // Everything else still scrolls.

    @Test
    fun `tab shows the next row after a press`() = Input.entries.forEach { input ->
        screenTest { screen ->
            screen.press("row-1", input)
            screen.key(Key.Tab)
            onNodeWithTag("row-2").assertIsFocused()
            screen.assertWhole("row-2")
        }
    }

    @Test
    fun `tab back to a pressed row shows it`() = forEachLayout { screen, input ->
        val tag = "row-${screen.layout.cutOff}"
        screen.press(tag, input)
        screen.key(Key.Tab, shift = true)
        screen.key(Key.Tab)
        onNodeWithTag(tag).assertIsFocused()
        screen.assertWhole(tag)
    }

    @Test
    fun `tab back to a pressed item in a row's own scroller shows it`() = Input.entries.forEach { input ->
        screenTest(setUp = { special = mapOf(1L to rowWithItsOwnScroller) }) { screen ->
            screen.press("inner", input)
            screen.key(Key.Tab, shift = true)
            screen.key(Key.Tab)
            onNodeWithTag("inner").assertIsFocused()
            screen.assertWhole("inner")
        }
    }

    @Test
    fun `an arrow key shows the next row after a press`() = forEachLayout { screen, input ->
        screen.press("row-0", input)
        // What the arrow keys and a D-pad do.
        runOnIdle { screen.focusManager.moveFocus(FocusDirection.Down) }
        waitForIdle()
        val tag = "row-${screen.layout.cutOff}"
        onNodeWithTag(tag).assertIsFocused()
        screen.assertWhole(tag)
    }

    @Test
    fun `an arrow key shows the next tile of a shelf after a press`() = Input.entries.forEach { input ->
        screenTest(setUp = { putShelfIn(1) }) { screen ->
            screen.press("tile-1", input)
            runOnIdle { screen.focusManager.moveFocus(FocusDirection.Right) }
            waitForIdle()
            onNodeWithTag("tile-2").assertIsFocused()
            screen.assertWhole("tile-2")
            assertTrue(screen.place("tile-2").x + 150 <= WINDOW, "whole sideways too")
        }
    }

    @Test
    fun `a scroll request shows a pressed row`() = listOf(true, false).forEach { focus ->
        Layout.entries.filter { it != Layout.REORDERABLE }.forEach { layout ->
            screenTest(layout) { screen ->
                val tag = "row-${layout.cutOff}"
                screen.press(tag, Input.MOUSE)
                runOnIdle { screen.request = ListScrollRequest(layout.cutOff, onlyIfHidden = true, focus = focus) }
                waitForIdle()
                screen.assertWhole(tag)
            }
        }
    }

    @Test
    fun `an accessibility service can show a pressed row`() = forEachLayout { screen, input ->
        val tag = "row-${screen.layout.cutOff}"
        screen.press(tag, input)
        onNodeWithTag(tag).performScrollTo()
        waitForIdle()
        screen.assertWhole(tag)
    }

    @Test
    fun `a screen reader that asks for the focus shows the row`() = forEachLayout { screen, input ->
        screen.press("row-0", input)
        val tag = "row-${screen.layout.cutOff}"
        onNodeWithTag(tag).performSemanticsAction(SemanticsActions.RequestFocus)
        waitForIdle()
        onNodeWithTag(tag).assertIsFocused()
        screen.assertWhole(tag)
    }

    @Test
    fun `a click that gives another row the focus shows that row`() = forEachLayout { screen, input ->
        val target = screen.layout.cutOff
        screen.onClick = { screen.requesters[target.toInt()].requestFocus() }
        screen.press("row-0", input)
        onNodeWithTag("row-$target").assertIsFocused()
        screen.assertWhole("row-$target")
    }

    /** A text field in row 1: its [height], the gap above it, and the share of it that ends with the cursor. */
    private enum class FieldSize(val height: Float, val gap: Float, val cursorEnd: Float) {
        /** The cursor is in the first line. */
        TALL(height = 180f, gap = 0f, cursorEnd = 0.15f),
        ONE_LINE(height = 24f, gap = 120f, cursorEnd = 0.6f),
    }

    /**
     * Presses the field tagged "field", which must come into view whole, then makes the window smaller, as a
     * keyboard does. From then on Compose keeps the cursor in view, not the whole field.
     */
    private fun pressedFieldIsShown(name: String, size: FieldSize, field: @Composable () -> Unit) =
        Input.entries.forEach { input ->
            val row: @Composable (Modifier) -> Unit = { modifier ->
                Box(modifier.fillMaxWidth().padding(top = size.gap.dp)) { field() }
            }
            screenTest(setUp = { special = mapOf(1L to row) }) { screen ->
                screen.assertCutOff("field")
                screen.press("field", input, at = Offset(20f, size.height / 8))
                onNodeWithTag("field").assertIsFocused()
                screen.assertWhole("field", message = "$name, $size, $input")
                runOnIdle { screen.windowHeight = KEYBOARD_WINDOW.dp }
                waitForIdle()
                val cursorEnd = screen.place("field").y + size.height * size.cursorEnd
                assertTrue(cursorEnd <= KEYBOARD_WINDOW, "$name, $size, $input: the cursor ends at $cursorEnd")
            }
        }

    private fun forEachField(test: (text: String, size: FieldSize) -> Unit) = listOf("", "some text").forEach { text ->
        FieldSize.entries.forEach { size -> test(text, size) }
    }

    @Test
    fun `a pressed text field is shown`() = forEachField { text, size ->
        pressedFieldIsShown("state field '$text'", size) {
            val state = remember { TextFieldState(text) }
            BasicTextField(state, Modifier.testTag("field").fillMaxWidth().height(size.height.dp))
        }
    }

    @Test
    @Suppress("DEPRECATION")
    fun `a pressed text field that is given its value is shown`() = forEachField { text, size ->
        pressedFieldIsShown("value field '$text'", size) {
            var value by remember { mutableStateOf(text) }
            BasicTextField(value, { value = it }, Modifier.testTag("field").fillMaxWidth().height(size.height.dp))
        }
    }

    @Test
    fun `a pressed form field is shown`() = listOf("", "some text").forEach { text ->
        pressedFieldIsShown("form field '$text'", FieldSize.TALL) {
            TextFieldListItem(
                model = TextFieldListModel(id = 1, label = "Label", text = text),
                actionSink = NoSink,
                modifier = Modifier.height(FieldSize.TALL.height.dp).testTag("field"),
                padding = PaddingValues(),
            )
        }
    }

    private companion object {
        const val COUNT = 10
        const val WINDOW = 400f
        const val KEYBOARD_WINDOW = 250f
        const val HOLD_MILLIS = 1_000L
        val STRINGS = MapStringProvider(SageComponentStrings.english) { it.toString() }
    }
}

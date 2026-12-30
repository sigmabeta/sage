package net.sigmabeta.sage.ui.composables

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.ImmutableSet
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentSetOf
import net.sigmabeta.sage.appcomm.ActionSink
import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.components.Level
import net.sigmabeta.sage.components.LevelBarListModel
import net.sigmabeta.sage.ui.MapStringProvider
import net.sigmabeta.sage.ui.SageComponentStrings
import kotlin.math.roundToInt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

private data class ToggleLevel(val levelId: String) : SageAction()

private val toggleLevelAction: (String) -> SageAction = { ToggleLevel(it) }

private val memoryLevels = persistentListOf(
    Level(id = "used", label = "Used", value = 25.0, valueText = "25 GB"),
    Level(id = "reserved", label = "Reserved", value = 10.0, valueText = "10 GB"),
    Level(id = "budget", label = "Budget", value = 20.0, valueText = "20 GB"),
)

@OptIn(ExperimentalTestApi::class)
class LevelBarLegendUiTest {
    private val rowPadding = PaddingValues(horizontal = 16.dp)
    private val sent = mutableListOf<SageAction>()
    private var colorScheme: ColorScheme? = null
    private var focusManager: FocusManager? = null

    private fun legendTag(levelId: String): String = "LevelBarListItem.legend.$levelId"

    private fun memoryModel(
        levels: ImmutableList<Level> = memoryLevels,
        hiddenLevelIds: ImmutableSet<String>? = null,
        onToggleLevel: ((String) -> SageAction)? = null,
    ) = LevelBarListModel(
        levelBarId = "memory",
        title = "Memory",
        levels = levels,
        end = 32.0,
        startLabel = "0 GB",
        endLabel = "32 GB",
        hiddenLevelIds = hiddenLevelIds,
        onToggleLevel = onToggleLevel,
    )

    private fun ComposeUiTest.render(
        model: () -> LevelBarListModel,
        layoutDirection: LayoutDirection = LayoutDirection.Ltr,
        width: Dp = 360.dp,
        keyboard: Boolean = false,
    ) {
        var keyboardRequested = false
        var inputModes: InputModeManager? = null
        setContent {
            MaterialTheme {
                if (keyboard) {
                    val manager = LocalInputModeManager.current
                    inputModes = manager
                    keyboardRequested = manager.requestInputMode(InputMode.Keyboard)
                }
                colorScheme = MaterialTheme.colorScheme
                ProvideSageRenderers(
                    stringProvider = MapStringProvider(SageComponentStrings.english) { it.toString() },
                ) {
                    CompositionLocalProvider(LocalLayoutDirection provides layoutDirection) {
                        Box(
                            modifier = Modifier
                                .width(width)
                                .background(MaterialTheme.colorScheme.background)
                                .testTag("row"),
                        ) {
                            LevelBarListItem(
                                model = model(),
                                actionSink = ActionSink { sent += it },
                                modifier = Modifier,
                                padding = rowPadding,
                            )
                        }
                    }
                }
            }
        }
        if (keyboard) {
            waitForIdle()
            assertTrue(
                keyboardRequested || inputModes?.inputMode == InputMode.Keyboard,
                "keyboard input mode was refused and inputMode is ${inputModes?.inputMode}",
            )
        }
    }

    private fun ComposeUiTest.assertShown(levelId: String, shown: Boolean) {
        val config = onNodeWithTag(legendTag(levelId)).fetchSemanticsNode().config
        assertEquals(Role.Switch, config[SemanticsProperties.Role])
        val expected = if (shown) ToggleableState.On else ToggleableState.Off
        assertEquals(expected, config[SemanticsProperties.ToggleableState])
    }

    private fun ComposeUiTest.barHasColor(color: Color): Boolean {
        val densityValue = density.density
        val barBounds = onNodeWithTag(LEVEL_BAR_GRAPHIC_TAG).fetchSemanticsNode().boundsInRoot
        val pixels = onNodeWithTag("row").captureToImage().toPixelMap()
        val y = (barBounds.top + 12f * densityValue).roundToInt().coerceIn(0, pixels.height - 1)
        val left = (barBounds.left + 2f * densityValue).roundToInt().coerceIn(0, pixels.width - 1)
        val right = (barBounds.right - 2f * densityValue).roundToInt().coerceIn(left, pixels.width - 1)
        return (left..right).any { x -> channelsNearlyEqual(color, pixels[x, y], tolerance = 16) }
    }

    @Test
    fun `legend items run from the start in declared order`() {
        LayoutDirection.entries.forEach { direction ->
            runComposeUiTest {
                render({ memoryModel() }, layoutDirection = direction, width = 412.dp)
                val items = memoryLevels.map { onNodeWithTag(legendTag(it.id)).fetchSemanticsNode().boundsInRoot }
                assertEquals(1, items.map { it.top }.distinct().size, "$direction: one line")
                val expected = if (direction == LayoutDirection.Rtl) items.reversed() else items
                assertEquals(expected, items.sortedBy { it.left }, "$direction")
                assertEquals(direction == LayoutDirection.Rtl, swatchOnTheRight(items.first()), "$direction: swatch")
            }
        }
    }

    private fun ComposeUiTest.swatchOnTheRight(item: Rect): Boolean {
        val inset = 14f * density.density
        val pixels = onNodeWithTag("row").captureToImage().toPixelMap()
        val primary = checkNotNull(colorScheme).primary
        val (left, right) = listOf(item.left + inset, item.right - inset)
            .map { pixels[it.roundToInt(), item.center.y.roundToInt()] == primary }
        assertTrue(left != right, "the swatch is at one end")
        return right
    }

    @Test
    fun `legend item is a switch with its label value and touch target`() = runComposeUiTest {
        render({ memoryModel() })
        val node = onNodeWithTag(legendTag("used")).fetchSemanticsNode()
        assertEquals(Role.Switch, node.config[SemanticsProperties.Role])
        assertEquals(ToggleableState.On, node.config[SemanticsProperties.ToggleableState])
        assertEquals(listOf("Used", "25 GB"), node.config[SemanticsProperties.Text].map { it.text })
        val target = 48f * density.density
        assertTrue(node.boundsInRoot.width >= target, "width ${node.boundsInRoot.width}")
        assertTrue(node.boundsInRoot.height >= target, "height ${node.boundsInRoot.height}")
    }

    @Test
    fun `row-owned tap hides and shows its Level without sending an action`() = runComposeUiTest {
        render({ memoryModel() })
        val primary = checkNotNull(colorScheme).primary
        assertShown("used", true)
        assertTrue(barHasColor(primary))
        onNodeWithTag(legendTag("used")).performClick()
        waitForIdle()
        assertShown("used", false)
        assertFalse(barHasColor(primary), "hidden Used should leave the bar")
        assertTrue(sent.isEmpty())
        onNodeWithTag(legendTag("used")).performClick()
        waitForIdle()
        assertShown("used", true)
        assertTrue(barHasColor(primary))
        assertTrue(sent.isEmpty())
    }

    @Test
    fun `a visible Level keeps its colour when others are hidden`() = runComposeUiTest {
        render({ memoryModel() })
        val scheme = checkNotNull(colorScheme)
        onNodeWithTag(legendTag("used")).performClick()
        waitForIdle()
        assertFalse(barHasColor(scheme.primary), "hidden Used leaves no primary")
        assertTrue(barHasColor(scheme.secondary), "Reserved keeps its secondary colour")
        onNodeWithTag(legendTag("budget")).performClick()
        waitForIdle()
        assertFalse(barHasColor(scheme.tertiary), "hidden Budget leaves no tertiary")
        assertTrue(barHasColor(scheme.secondary), "Reserved stays secondary")
    }

    @Test
    fun `all Levels can be hidden at once`() = runComposeUiTest {
        render({ memoryModel() })
        val scheme = checkNotNull(colorScheme)
        listOf("used", "reserved", "budget").forEach { id ->
            onNodeWithTag(legendTag(id)).performClick()
            waitForIdle()
            assertShown(id, false)
        }
        assertFalse(barHasColor(scheme.primary))
        assertFalse(barHasColor(scheme.secondary))
        assertFalse(barHasColor(scheme.tertiary))
        onNodeWithTag(LEVEL_BAR_START_LABEL_TAG).assertIsDisplayed()
        onNodeWithTag(LEVEL_BAR_END_LABEL_TAG).assertIsDisplayed()
    }

    @Test
    fun `ViewModel-owned tap sends the action until a new model arrives`() = runComposeUiTest {
        var model by mutableStateOf(
            memoryModel(hiddenLevelIds = persistentSetOf(), onToggleLevel = toggleLevelAction),
        )
        render({ model })
        val primary = checkNotNull(colorScheme).primary
        assertShown("used", true)
        assertTrue(barHasColor(primary))
        onNodeWithTag(legendTag("used")).performClick()
        waitForIdle()
        assertEquals(listOf<SageAction>(ToggleLevel("used")), sent)
        assertShown("used", true)
        assertTrue(barHasColor(primary))
        runOnIdle { model = model.copy(hiddenLevelIds = persistentSetOf("used")) }
        waitForIdle()
        assertShown("used", false)
        assertFalse(barHasColor(primary))
    }

    @Test
    fun `switching from ViewModel-owned to row-owned starts with all shown`() = runComposeUiTest {
        var model by mutableStateOf(
            memoryModel(hiddenLevelIds = persistentSetOf("used"), onToggleLevel = toggleLevelAction),
        )
        render({ model })
        assertShown("used", false)
        runOnIdle { model = memoryModel() }
        waitForIdle()
        assertShown("used", true)
        assertTrue(barHasColor(checkNotNull(colorScheme).primary))
    }

    @Test
    fun `row-owned hidden id survives its Level disappearing and coming back`() = runComposeUiTest {
        var model by mutableStateOf(memoryModel())
        render({ model })
        onNodeWithTag(legendTag("used")).performClick()
        waitForIdle()
        assertShown("used", false)
        val withoutUsed = persistentListOf(
            Level(id = "reserved", label = "Reserved", value = 10.0, valueText = "10 GB"),
            Level(id = "budget", label = "Budget", value = 20.0, valueText = "20 GB"),
        )
        runOnIdle { model = memoryModel(levels = withoutUsed) }
        waitForIdle()
        onNodeWithTag(legendTag("used")).assertDoesNotExist()
        runOnIdle { model = memoryModel() }
        waitForIdle()
        assertShown("used", false)
    }

    /** Renders the row at the top of a lazy list that is too short to keep it when scrolled away. */
    private fun ComposeUiTest.renderInList(model: () -> LevelBarListModel) {
        setContent {
            focusManager = LocalFocusManager.current
            MaterialTheme {
                ProvideSageRenderers(
                    stringProvider = MapStringProvider(SageComponentStrings.english) { it.toString() },
                ) {
                    Box(
                        modifier = Modifier
                            .width(360.dp)
                            .height(160.dp)
                            .background(MaterialTheme.colorScheme.background),
                    ) {
                        LazyColumn(modifier = Modifier.fillMaxSize().testTag("list")) {
                            item(key = "bar") {
                                LevelBarListItem(model(), ActionSink { sent += it }, Modifier, rowPadding)
                            }
                            items((1L..12L).toList(), key = { it }) { id ->
                                Box(Modifier.fillMaxWidth().height(80.dp).testTag("filler-$id"))
                            }
                        }
                    }
                }
            }
        }
    }

    private fun ComposeUiTest.scrollAway() {
        // A focused row would stay composed.
        runOnIdle { focusManager?.clearFocus() }
        waitForIdle()
        onNodeWithTag("list").performScrollToIndex(12)
        waitForIdle()
        onNodeWithTag("filler-12").assertIsDisplayed()
        onNodeWithTag(legendTag("used")).assertDoesNotExist()
    }

    private fun ComposeUiTest.scrollBack() {
        onNodeWithTag("list").performScrollToIndex(0)
        waitForIdle()
    }

    @Test
    fun `row-owned hidden id survives disposal in a lazy list`() = runComposeUiTest {
        renderInList { memoryModel() }
        onNodeWithTag(legendTag("used")).performClick()
        waitForIdle()
        assertShown("used", false)
        scrollAway()
        scrollBack()
        assertShown("used", false)
    }

    @Test
    fun `a ViewModel-owned row forgets the ids it hid before it was disposed`() = runComposeUiTest {
        var model by mutableStateOf(memoryModel())
        renderInList { model }
        onNodeWithTag(legendTag("used")).performClick()
        waitForIdle()
        assertShown("used", false)
        scrollAway()
        model = memoryModel(hiddenLevelIds = persistentSetOf("budget"), onToggleLevel = toggleLevelAction)
        scrollBack()
        assertShown("used", true)
        assertShown("budget", false)
        scrollAway()
        model = memoryModel()
        scrollBack()
        assertShown("used", true)
        assertShown("budget", true)
    }

    @Test
    fun `row-owned hidden id survives save and restore`() = runComposeUiTest {
        val host = SaveAndRestoreHost()
        setContent {
            host.Host {
                MaterialTheme {
                    colorScheme = MaterialTheme.colorScheme
                    ProvideSageRenderers(
                        stringProvider = MapStringProvider(SageComponentStrings.english) { it.toString() },
                    ) {
                        Box(
                            modifier = Modifier
                                .width(360.dp)
                                .background(MaterialTheme.colorScheme.background)
                                .testTag("row"),
                        ) {
                            LevelBarListItem(memoryModel(), ActionSink { sent += it }, Modifier, rowPadding)
                        }
                    }
                }
            }
        }
        onNodeWithTag(legendTag("used")).performClick()
        waitForIdle()
        assertShown("used", false)
        host.saveAndRestore(this)
        assertShown("used", false)
        assertFalse(barHasColor(checkNotNull(colorScheme).primary))
    }

    @Test
    fun `a new screen starts with every Level shown`() = runComposeUiTest {
        var screen by mutableStateOf(1)
        setContent {
            MaterialTheme {
                ProvideSageRenderers(
                    stringProvider = MapStringProvider(SageComponentStrings.english) { it.toString() },
                ) {
                    Box(
                        modifier = Modifier
                            .width(360.dp)
                            .background(MaterialTheme.colorScheme.background),
                    ) {
                        when (screen) {
                            1, 3 -> LevelBarListItem(memoryModel(), ActionSink { sent += it }, Modifier, rowPadding)
                            else -> Box(Modifier)
                        }
                    }
                }
            }
        }
        onNodeWithTag(legendTag("used")).performClick()
        waitForIdle()
        assertShown("used", false)
        runOnIdle { screen = 2 }
        waitForIdle()
        runOnIdle { screen = 3 }
        waitForIdle()
        assertShown("used", true)
    }

    private fun ComposeUiTest.toggleWithKey(key: Key) {
        onNodeWithTag(legendTag("used")).performSemanticsAction(SemanticsActions.RequestFocus)
        waitForIdle()
        onRoot().performKeyInput { pressKey(key) }
        waitForIdle()
        assertShown("used", false)
    }

    @Test
    fun `legend item toggles with Space`() = runComposeUiTest {
        render({ memoryModel() }, keyboard = true)
        toggleWithKey(Key.Spacebar)
    }

    @Test
    fun `legend item toggles with Enter`() = runComposeUiTest {
        render({ memoryModel() }, keyboard = true)
        toggleWithKey(Key.Enter)
    }
}

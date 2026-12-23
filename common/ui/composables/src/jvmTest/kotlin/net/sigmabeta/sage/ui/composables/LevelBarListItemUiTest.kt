package net.sigmabeta.sage.ui.composables

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.width
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import net.sigmabeta.sage.appcomm.ActionSink
import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.components.Level
import net.sigmabeta.sage.components.LevelBarListModel
import net.sigmabeta.sage.ui.MapStringProvider
import net.sigmabeta.sage.ui.SageComponentStrings
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class LevelBarListItemUiTest {
    private val rowPadding = PaddingValues(horizontal = 16.dp)
    private val sent = mutableListOf<SageAction>()
    private var colorScheme: ColorScheme? = null

    private fun memoryModel(
        levels: ImmutableList<Level> = persistentListOf(
            Level(id = "used", label = "Used", value = 25.0, valueText = "25 GB"),
            Level(id = "reserved", label = "Reserved", value = 10.0, valueText = "10 GB"),
            Level(id = "budget", label = "Budget", value = 20.0, valueText = "20 GB"),
        ),
        title: String? = "Memory",
        barDescription: String? = null,
    ) = LevelBarListModel(
        levelBarId = "memory",
        title = title,
        levels = levels,
        end = 32.0,
        startLabel = "0 GB",
        endLabel = "32 GB",
        barDescription = barDescription,
    )

    private fun ComposeUiTest.render(
        model: LevelBarListModel,
        layoutDirection: LayoutDirection = LayoutDirection.Ltr,
        width: Dp = 360.dp,
    ) {
        setContent {
            MaterialTheme {
                colorScheme = MaterialTheme.colorScheme
                ProvideSageRenderers(
                    stringProvider = MapStringProvider(SageComponentStrings.english) { it.toString() },
                ) {
                    CompositionLocalProvider(LocalLayoutDirection provides layoutDirection) {
                        Box(Modifier.width(width).testTag("row")) {
                            model.Content(
                                sink = ActionSink { sent += it },
                                debug = false,
                                mod = Modifier,
                                pad = rowPadding,
                            )
                        }
                    }
                }
            }
        }
    }

    private fun channelsNearlyEqual(expected: Color, actual: Color, tolerance: Int = 4): Boolean {
        val expectedArgb = expected.toArgb()
        val actualArgb = actual.toArgb()
        fun channel(argb: Int, shift: Int) = (argb shr shift) and 0xFF
        return abs(channel(expectedArgb, 16) - channel(actualArgb, 16)) <= tolerance &&
            abs(channel(expectedArgb, 8) - channel(actualArgb, 8)) <= tolerance &&
            abs(channel(expectedArgb, 0) - channel(actualArgb, 0)) <= tolerance &&
            abs(channel(expectedArgb, 24) - channel(actualArgb, 24)) <= tolerance
    }

    private fun PixelMap.colorAt(xDp: Float, yDp: Float, density: Float): Color =
        this[(xDp * density).roundToInt().coerceIn(0, width - 1), (yDp * density).roundToInt().coerceIn(0, height - 1)]

    @Test
    fun `row has no click action and its legend items are read-only`() = runComposeUiTest {
        render(memoryModel())
        onNodeWithTag("LevelBarListModel").assertHasNoClickAction()
        onNodeWithText("Used").assertHasNoClickAction()
        onNodeWithText("25 GB").assertHasNoClickAction()
        assertTrue(sent.isEmpty())
    }

    @Test
    fun `a Level at or below the start keeps its legend item`() = runComposeUiTest {
        render(
            memoryModel(
                levels = persistentListOf(
                    Level(id = "used", label = "Used", value = 0.0, valueText = "0 GB"),
                    Level(id = "reserved", label = "Reserved", value = -5.0, valueText = "-5 GB"),
                    Level(id = "budget", label = "Budget", value = 12.0, valueText = "12 GB"),
                ),
            ),
        )
        onNodeWithText("Used").assertExists()
        onNodeWithText("0 GB").assertExists()
        onNodeWithText("Reserved").assertExists()
        onNodeWithText("-5 GB").assertExists()
        onNodeWithText("Budget").assertExists()
        onNodeWithText("12 GB").assertExists()
    }

    @Test
    fun `title labels legend labels and values are shown`() = runComposeUiTest {
        render(memoryModel())
        onNodeWithText("Memory").assertExists()
        onNodeWithText("Used").assertExists()
        onNodeWithText("25 GB").assertExists()
        onNodeWithText("Reserved").assertExists()
        onNodeWithText("10 GB").assertExists()
        onNodeWithText("Budget").assertExists()
        onNodeWithText("20 GB").assertExists()

        onNodeWithTag(LEVEL_BAR_START_LABEL_TAG).assertExists()
        onNodeWithTag(LEVEL_BAR_END_LABEL_TAG).assertExists()
        onNodeWithContentDescription("0 GB, 32 GB").assertExists()
        val barNode = onNodeWithTag(LEVEL_BAR_BAR_TAG).fetchSemanticsNode()
        assertEquals(
            listOf("0 GB, 32 GB"),
            barNode.config[SemanticsProperties.ContentDescription],
        )
    }

    @Test
    fun `bar node reads the description before the start and end labels`() = runComposeUiTest {
        render(memoryModel(barDescription = "Used is 5 GB over Budget"))
        onNodeWithContentDescription("Used is 5 GB over Budget, 0 GB, 32 GB").assertExists()
    }

    @Test
    fun `right-to-left puts the start at the right`() = runComposeUiTest {
        render(memoryModel(), layoutDirection = LayoutDirection.Rtl)
        val startBounds = onNodeWithTag(LEVEL_BAR_START_LABEL_TAG).fetchSemanticsNode().boundsInRoot
        val endBounds = onNodeWithTag(LEVEL_BAR_END_LABEL_TAG).fetchSemanticsNode().boundsInRoot
        assertTrue(
            startBounds.left > endBounds.left,
            "start label should be on the right: start=$startBounds end=$endBounds",
        )
    }

    @Test
    fun `right-to-left mirrors the bar drawing`() = runComposeUiTest {
        val singleLevel = persistentListOf(
            Level(id = "used", label = "Used", value = 8.0, valueText = "8 GB"),
        )
        render(memoryModel(levels = singleLevel), layoutDirection = LayoutDirection.Rtl)
        val primary = checkNotNull(colorScheme).primary
        val pixels = onNodeWithTag("row").captureToImage().toPixelMap()
        val rightPixel = pixels.colorAt(xDp = 324f, yDp = BAR_CENTER_Y_DP, density = density.density)
        val leftPixel = pixels.colorAt(xDp = 36f, yDp = BAR_CENTER_Y_DP, density = density.density)
        assertTrue(
            channelsNearlyEqual(primary, rightPixel),
            "primary Level should be on the right in right-to-left: expected $primary got $rightPixel",
        )
        assertTrue(
            !channelsNearlyEqual(primary, leftPixel),
            "left side of the bar should not be primary: got $leftPixel",
        )
    }

    private companion object {
        const val BAR_CENTER_Y_DP = 56f
    }
}

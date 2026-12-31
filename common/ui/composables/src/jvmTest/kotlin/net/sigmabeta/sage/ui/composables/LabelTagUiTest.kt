package net.sigmabeta.sage.ui.composables

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.v2.runComposeUiTest
import net.sigmabeta.sage.components.LabelTone
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class LabelTagUiTest {
    private data class ToneColors(val container: Color, val content: Color)

    @Test
    fun `each label tone uses its theme colours and is 24 dp high`() = runComposeUiTest {
        val expected = mutableMapOf<LabelTone, ToneColors>()
        setContent {
            MaterialTheme {
                val scheme = MaterialTheme.colorScheme
                expected[LabelTone.HIGHLIGHT] = ToneColors(scheme.primaryContainer, scheme.onPrimaryContainer)
                expected[LabelTone.NOTICE] = ToneColors(scheme.tertiaryContainer, scheme.onTertiaryContainer)
                expected[LabelTone.NEUTRAL] = ToneColors(scheme.surfaceContainerHighest, scheme.onSurface)
                Column {
                    LabelTone.entries.forEach { tone ->
                        LabelTag(
                            text = "Label ${tone.name}",
                            tone = tone,
                            modifier = Modifier.testTag("tag-${tone.name}"),
                        )
                    }
                }
            }
        }

        assertEquals(LabelTone.entries.toSet(), expected.keys)
        val pxPerDp = density.density
        LabelTone.entries.forEach { tone ->
            val node = onNodeWithTag("tag-${tone.name}").fetchSemanticsNode()
            assertEquals(24f * pxPerDp, node.size.height.toFloat(), 1.5f, "$tone height")
            val pixels = onNodeWithTag("tag-${tone.name}").captureToImage().toPixelMap()
            val colors = (0 until pixels.height).flatMap { y ->
                (0 until pixels.width).map { x -> pixels[x, y] }
            }
            val colorsForTone = checkNotNull(expected[tone])
            assertTrue(
                colors.any { channelsNearlyEqual(colorsForTone.container, it, tolerance = 8) },
                "$tone draws its container colour",
            )
            assertTrue(
                colors.any { channelsNearlyEqual(colorsForTone.content, it, tolerance = 8) },
                "$tone draws its content colour",
            )
        }
    }
}

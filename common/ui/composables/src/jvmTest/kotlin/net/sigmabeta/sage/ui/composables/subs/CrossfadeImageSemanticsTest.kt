package net.sigmabeta.sage.ui.composables.subs

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import net.sigmabeta.sage.images.ImageCollage
import net.sigmabeta.sage.images.SourceInfo
import net.sigmabeta.sage.ui.Icon
import net.sigmabeta.sage.ui.composables.LocalSageRenderers
import net.sigmabeta.sage.ui.composables.SageRenderers
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * A [CrossfadeImage] labels itself once, whatever its load state draws.
 *
 * The accessibility label sits on the container rather than on the branch that is drawing, so a
 * screen reader — and anything fingerprinting the tree — sees the same node before, during and after
 * a load.
 */
@OptIn(ExperimentalTestApi::class)
class CrossfadeImageSemanticsTest {
    private companion object {
        const val LABEL = "Cover art"
        const val CELL_DP = 120
    }

    private fun ComposeUiTest.render(
        sourceInfo: SourceInfo,
        contentDescription: String? = LABEL,
        placeholderIcon: Boolean = true,
        simulateError: Boolean = false,
        renderers: SageRenderers = SageRenderers(),
    ) {
        setContent {
            CompositionLocalProvider(LocalSageRenderers provides renderers) {
                MaterialTheme {
                    Box(Modifier.size(CELL_DP.dp).testTag("cell")) {
                        CrossfadeImage(
                            sourceInfo = sourceInfo,
                            imagePlaceholder = Icon.Album,
                            contentDescription = contentDescription,
                            modifier = Modifier.fillMaxSize(),
                            placeholderIcon = placeholderIcon,
                            forceGenBitmap = false,
                            simulateError = simulateError,
                        )
                    }
                }
            }
        }
    }

    /** One label node in both trees, filling the cell: no branch under it repeats the label. */
    private fun ComposeUiTest.assertOneLabelOverTheCell() {
        onAllNodesWithContentDescription(LABEL, useUnmergedTree = true).assertCountEquals(1)
        onAllNodesWithContentDescription(LABEL).assertCountEquals(1)

        val cell = onNodeWithTag("cell").fetchSemanticsNode().boundsInRoot
        val label = onNodeWithContentDescription(LABEL).fetchSemanticsNode().boundsInRoot
        assertEquals(cell.width, label.width, 0.5f, "the label is the image's full bounds")
        assertEquals(cell.height, label.height, 0.5f, "the label is the image's full bounds")
    }

    @Test
    fun `a loading image with the placeholder icon has one label`() = runComposeUiTest {
        render(SourceInfo(info = null))

        onNodeWithContentDescription(LABEL)
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Image))
        assertOneLabelOverTheCell()
    }

    @Test
    fun `a loading image that draws nothing has one label`() = runComposeUiTest {
        // Hold the clock so the request is still unresolved: nothing is drawn in the frame, and the
        // surface that refuses the placeholder stand-in would previously have exposed no label.
        mainClock.autoAdvance = false
        render(SourceInfo(info = "https://images.invalid/cover.png"), placeholderIcon = false)

        assertOneLabelOverTheCell()
    }

    @Test
    fun `an error image has one label`() = runComposeUiTest {
        render(SourceInfo(info = "https://images.invalid/cover.png"), simulateError = true)

        assertOneLabelOverTheCell()
    }

    @Test
    fun `a collage has one label for the group`() = runComposeUiTest {
        render(SourceInfo(ImageCollage(listOf("https://images.invalid/a.png", "https://images.invalid/b.png"))))

        assertOneLabelOverTheCell()
    }

    @Test
    fun `an app image renderer keeps drawing and keeps the label`() = runComposeUiTest {
        var received: String? = null
        val renderers = SageRenderers(
            imageContentFor = { source ->
                if (source.info is String) {
                    { _, placeholder, description, modifier ->
                        received = description
                        ErrorImage(placeholder, description, modifier)
                    }
                } else {
                    null
                }
            },
        )

        render(SourceInfo(info = "pdf://document"), renderers = renderers)

        // The app draws its own image, so it labels it as before rather than the container.
        assertEquals(LABEL, received)
        onAllNodesWithContentDescription(LABEL, useUnmergedTree = true).assertCountEquals(1)
    }

    @Test
    fun `an image without a description adds no label`() = runComposeUiTest {
        render(SourceInfo(info = "https://images.invalid/cover.png"), contentDescription = null, simulateError = true)

        onAllNodesWithContentDescription(LABEL).assertCountEquals(0)
    }
}

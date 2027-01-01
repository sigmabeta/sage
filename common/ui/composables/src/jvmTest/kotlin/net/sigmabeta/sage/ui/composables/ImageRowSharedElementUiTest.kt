package net.sigmabeta.sage.ui.composables

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.components.ImageNameCaptionListModel
import net.sigmabeta.sage.components.ImageNameListModel
import net.sigmabeta.sage.components.ListModel
import net.sigmabeta.sage.images.SourceInfo
import net.sigmabeta.sage.ui.Icon
import net.sigmabeta.sage.ui.MapStringProvider
import net.sigmabeta.sage.ui.SageComponentStrings
import kotlin.test.Test
import kotlin.test.assertTrue

/** A row's image flies between two screens that both show it. */
@OptIn(ExperimentalTestApi::class, ExperimentalSharedTransitionApi::class)
class ImageRowSharedElementUiTest {
    private val image = SourceInfo("generated://artwork/1")
    private var lowerScreen by mutableStateOf(false)

    @Composable
    private fun TwoScreens(model: ListModel) = SharedTransitionLayout {
        CompositionLocalProvider(LocalSharedTransitionScope provides this) {
            // Only fades, so that nothing but a shared element moves.
            AnimatedContent(lowerScreen, transitionSpec = { fadeIn() togetherWith fadeOut() using null }) { lower ->
                CompositionLocalProvider(LocalScreenTransitionScope provides this) {
                    Column {
                        Spacer(Modifier.height(if (lower) 200.dp else 0.dp))
                        model.Content({ }, false, Modifier, PaddingValues())
                    }
                }
            }
        }
    }

    private fun ComposeUiTest.imageTops(): List<Float> =
        onAllNodesWithTag("image", useUnmergedTree = true).fetchSemanticsNodes().map { it.positionInRoot.y }

    private fun assertImageFlies(model: ListModel) = runComposeUiTest {
        setContent {
            MaterialTheme {
                ProvideSageRenderers(
                    stringProvider = MapStringProvider(SageComponentStrings.english) { it.toString() },
                    renderers = SageRenderers(
                        imageContentFor = { { _, _, _, modifier -> Box(modifier.testTag("image")) } },
                    ),
                ) {
                    TwoScreens(model)
                }
            }
        }
        val start = imageTops().single()
        mainClock.autoAdvance = false
        lowerScreen = true
        mainClock.advanceTimeBy(FLIGHT_MILLIS)
        val flying = imageTops()
        mainClock.autoAdvance = true
        waitForIdle()
        val end = imageTops().single()

        assertTrue(flying.any { it > start + 1f && it < end - 1f }, "from $start to $end, in flight at $flying")
    }

    @Test
    fun `the image of an image and name row flies`() =
        assertImageFlies(ImageNameListModel(1L, "Name", image, Icon.Album, clickAction = SageAction.Noop))

    @Test
    fun `the image of an image, name and caption row flies`() =
        assertImageFlies(
            ImageNameCaptionListModel(1L, "Name", "Caption", image, Icon.Album, clickAction = SageAction.Noop),
        )

    private companion object {
        const val FLIGHT_MILLIS = 100L
    }
}

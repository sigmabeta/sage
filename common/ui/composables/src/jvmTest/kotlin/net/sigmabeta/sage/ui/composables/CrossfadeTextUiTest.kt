package net.sigmabeta.sage.ui.composables

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class CrossfadeTextUiTest {
    private var text by mutableStateOf(OLD)

    private fun ComposeUiTest.host(content: @Composable () -> Unit) {
        mainClock.autoAdvance = false
        setContent { MaterialTheme { content() } }
        mainClock.advanceTimeByFrame()
    }

    private fun ComposeUiTest.change() {
        text = NEW
        mainClock.advanceTimeByFrame()
    }

    private fun ComposeUiTest.pixels(tag: String): IntArray =
        onNodeWithTag(tag).captureToImage().toPixelMap().buffer

    private fun ComposeUiTest.width(): Float = onNodeWithTag(TAG).fetchSemanticsNode().boundsInRoot.width

    @Composable
    private fun Sample(animationScale: Float?) {
        Box { CrossfadeText(text = text, animationScale = animationScale, modifier = Modifier.testTag(TAG)) }
    }

    @Composable
    private fun Pair(
        animationScale: Float?,
        reference: AnimatedContentTransitionScope<String>.() -> ContentTransform,
    ) {
        val frame = Modifier.width(300.dp).height(40.dp).background(Color.White)
        Column {
            Box(frame.testTag("actual")) { CrossfadeText(text = text, animationScale = animationScale) }
            Box(frame.testTag("reference")) {
                AnimatedContent(targetState = text, transitionSpec = reference) { Text(it) }
            }
        }
    }

    /** Compares every frame of the crossfade with the reference, and that the text really changed. */
    private fun ComposeUiTest.assertFramesMatch() {
        val before = pixels("actual")
        change()
        val distinct = mutableSetOf<Int>()
        repeat(FRAMES) { frame ->
            val actual = pixels("actual")
            assertContentEquals(pixels("reference"), actual, "frame $frame")
            distinct += actual.contentHashCode()
            mainClock.advanceTimeByFrame()
        }
        assertFalse(before.contentEquals(pixels("actual")), "the text changed")
        assertTrue(distinct.size > 3, "the change is animated: ${distinct.size} distinct frames")
    }

    @Test
    fun `the default transition is Compose's own at any animation scale`() = runComposeUiTest {
        host {
            CompositionLocalProvider(LocalAnimationScale provides 4f) {
                Pair(animationScale = null) { fadeIn() togetherWith fadeOut() }
            }
        }
        assertFramesMatch()
    }

    @Test
    fun `an animation scale gives the shared fades and size spring`() = runComposeUiTest {
        host {
            Pair(animationScale = 2f) {
                (fadeIn(tween(2 * BASE_FADE_IN_MILLIS)) togetherWith fadeOut(tween(2 * BASE_FADE_OUT_MILLIS))) using
                    SizeTransform { _, _ -> spring(stiffness = BASE_SLIDE_STIFFNESS / 4f) }
            }
        }
        assertFramesMatch()
    }

    @Test
    fun `a larger animation scale takes longer`() {
        var normal = 0f
        var slow = 0f
        runComposeUiTest {
            host { Sample(animationScale = 1f) }
            change()
            mainClock.advanceTimeBy(150)
            normal = width()
        }
        text = OLD
        runComposeUiTest {
            host { Sample(animationScale = 4f) }
            val start = width()
            change()
            mainClock.advanceTimeBy(150)
            slow = width()
            assertTrue(slow > start, "the slow change has started: $start to $slow")
        }
        assertTrue(slow < normal, "scale 4 is behind scale 1: $slow, $normal")
    }

    @Test
    fun `an animation scale of zero settles within a few frames`() = runComposeUiTest {
        host { Sample(animationScale = 0f) }
        change()
        repeat(3) { mainClock.advanceTimeByFrame() }
        val early = width()
        mainClock.advanceTimeBy(2_000)
        assertEquals(width(), early)
    }

    @Test
    fun `only the scaled transition leaves the outgoing text out of the semantics`() {
        runComposeUiTest {
            host { Sample(animationScale = null) }
            change()
            mainClock.advanceTimeBy(48)
            onNodeWithText(OLD).assertExists()
            onNodeWithText(NEW).assertExists()
        }
        text = OLD
        runComposeUiTest {
            host { Sample(animationScale = 4f) }
            change()
            mainClock.advanceTimeBy(48)
            onNodeWithText(OLD).assertDoesNotExist()
            onNodeWithText(NEW).assertExists()
        }
    }

    private companion object {
        const val TAG = "text"
        const val OLD = "8 GB"
        const val NEW = "128 GB in total"
        const val FRAMES = 40
    }
}

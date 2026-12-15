package net.sigmabeta.sage.ui.pagestrip

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * A press held while the viewport resizes, in a wide viewport: telephoto owns the press, so the
 * strip leaves the resize to it until the press ends, and then puts the Focused page where the
 * resize rule ([resize]) says from where the strip was before the resize.
 */
@OptIn(ExperimentalTestApi::class)
class StripPressResizeUiTest {
    /** Steps [width] and [height] to [toWidth] x [toHeight] over a few frames, as an app's chrome animates. */
    private fun ComposeUiTest.animateSize(
        width: Dp,
        height: Dp,
        toWidth: Dp,
        toHeight: Dp,
        apply: (width: Dp, height: Dp) -> Unit,
    ) {
        repeat(RESIZE_STEPS) { step ->
            val progress = (step + 1) / RESIZE_STEPS.toFloat()
            apply(width + (toWidth - width) * progress, height + (toHeight - height) * progress)
            mainClock.advanceTimeByFrame()
        }
    }

    /**
     * Shows five Pages at [width] x [height] on Page 3, holds a press at the centre while the viewport
     * animates to [toWidth] x [toHeight], releases it and lets the strip settle. Returns the strip
     * with where it sat before the press.
     */
    private fun ComposeUiTest.pressAcrossResize(
        width: Dp,
        height: Dp,
        toWidth: Dp,
        toHeight: Dp,
    ): Pair<SizedStrip, Pair<DocumentStripLayout, Float>> {
        val sized = SizedStrip(width, height)
        show(sized, initialPage = 2)
        val before = checkNotNull(sized.strip.state.strip.drawnScroll)
        mainClock.autoAdvance = false

        onNodeWithTag(VIEWPORT).performTouchInput { down(center) }
        mainClock.advanceTimeByFrame()
        animateSize(width, height, toWidth, toHeight) { w, h ->
            sized.width = w
            sized.height = h
        }
        onNodeWithTag(VIEWPORT).performTouchInput { up() }
        mainClock.autoAdvance = true
        mainClock.advanceTimeBy(TAP_SETTLE_MS)
        waitForIdle()
        return sized to before
    }

    private fun ComposeUiTest.assertPlacedByResize(sized: SizedStrip, before: Pair<DocumentStripLayout, Float>) {
        val after = checkNotNull(sized.strip.state.strip.drawnScroll)
        val expected = resize(before.first, before.second, after.first, PagePosition(0, 2)).offset
        assertEquals(2, sized.strip.state.focusedPage, "the resize kept the focus")
        assertEquals(expected, after.second, RESIZE_TOLERANCE_PX, "the strip sits where the resize rule says")
        assertEquals(after.second, announcedOffset(), RESIZE_TOLERANCE_PX, "telephoto has the strip there too")
    }

    @Test
    fun `a press held while a wide viewport grows wider ends with the focused page where the resize puts it`() =
        runComposeUiTest {
            // 400 x 300: one 231-wide Page fits fully; at 700, three do, so Page 3 is placed afresh,
            // centred. Telephoto alone would reveal Page 2 and focus it.
            val (sized, before) = pressAcrossResize(400.dp, 300.dp, toWidth = 700.dp, toHeight = 300.dp)

            assertPlacedByResize(sized, before)
            assertTrue(distanceFromCentre(2) < 1.dp, "page 3 is centred: ${distanceFromCentre(2)} off")
        }

    @Test
    fun `a press held while a wide viewport gets shorter ends with the focused page where the resize puts it`() =
        runComposeUiTest {
            // 800 wide: the Pages shrink from 277 to 231 wide, and telephoto alone leaves the strip
            // about 23 pixels from where the resize rule keeps the point under the centre.
            val (sized, before) = pressAcrossResize(800.dp, 360.dp, toWidth = 800.dp, toHeight = 300.dp)

            assertPlacedByResize(sized, before)
        }

    @Test
    fun `a press that pans across a resize stays where the pan left it`() = runComposeUiTest {
        val sized = SizedStrip(width = 800.dp, height = 360.dp)
        show(sized, initialPage = 2)
        mainClock.autoAdvance = false

        onNodeWithTag(VIEWPORT).performTouchInput {
            down(center)
            repeat(2) { moveBy(Offset(-px(40.dp), 0f)) }
        }
        mainClock.advanceTimeByFrame()
        animateSize(800.dp, 360.dp, 800.dp, 300.dp) { w, h ->
            sized.width = w
            sized.height = h
        }
        onNodeWithTag(VIEWPORT).performTouchInput { up() }
        mainClock.advanceTimeByFrame()
        val released = announcedOffset()
        mainClock.autoAdvance = true
        mainClock.advanceTimeBy(TAP_SETTLE_MS)
        waitForIdle()

        // A pan is the user's: nothing pulls the strip to the resize rule's place afterwards.
        assertEquals(released, announcedOffset(), RESIZE_TOLERANCE_PX, "the strip stays where the pan left it")
    }

    @Test
    fun `a tap on a placeholder's control across a resize ends with the focused page where the resize puts it`() =
        runComposeUiTest {
            // Document 2 stays opening, so its placeholder fills its place, and the press lands on a
            // control inside it.
            val source = FakeSource().apply { hold(2L) }
            val strip = DocStrip(source, listOf(document(1), document(2), document(3)), width = 800.dp, height = 360.dp)
            var clicks = 0
            setTestContent {
                strip.state = rememberDocumentStripState(2L, 0, onFocusedChange = { _, _ -> })
                strip.scope = rememberCoroutineScope()
                Box(Modifier.viewport(strip.width, strip.height)) {
                    DocumentStrip(
                        state = strip.state,
                        documents = strip.documents,
                        source = strip.source,
                        onTap = {},
                        modifier = Modifier.fillMaxSize(),
                        pageDescription = { key, page -> describe(key, page) },
                        placeholder = { key, _ ->
                            Box(Modifier.fillMaxSize().testTag(placeholderTag(key)).clickable { clicks++ })
                        },
                    )
                }
            }
            waitForIdle()
            val before = checkNotNull(strip.state.drawnScroll)
            mainClock.autoAdvance = false

            // On the placeholder's first Page, which is on screen; its other Pages may not be.
            val onFirstPage = px(100.dp)
            onNodeWithTag(placeholderTag(2L)).performTouchInput { down(Offset(onFirstPage, centerY)) }
            mainClock.advanceTimeByFrame()
            animateSize(800.dp, 360.dp, 800.dp, 300.dp) { w, h ->
                strip.width = w
                strip.height = h
            }
            onNodeWithTag(VIEWPORT).performTouchInput { up() }
            mainClock.autoAdvance = true
            mainClock.advanceTimeBy(TAP_SETTLE_MS)
            waitForIdle()

            assertEquals(1, clicks, "the control was tapped")
            assertEquals(StripFocus(2L, 0), strip.state.focused)
            val after = checkNotNull(strip.state.drawnScroll)
            val expected = resize(before.first, before.second, after.first, PagePosition(1, 0)).offset
            assertEquals(expected, after.second, RESIZE_TOLERANCE_PX, "the strip sits where the resize rule says")
            // The placeholder is drawn there: document 2 starts where the layout puts it.
            val left = onNodeWithTag(placeholderTag(2L)).getUnclippedBoundsInRoot().left - viewportBounds().left
            val expectedLeft = (after.first.documentStart(1) - expected) / stripDensity
            assertEquals(expectedLeft, left.value, 1f, "document 2's placeholder is in place")
        }

    private companion object {
        const val RESIZE_STEPS = 8
    }
}

@file:OptIn(ExperimentalTestApi::class)

package net.sigmabeta.sage.ui.viewer

import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.saveable.SaveableStateRegistry
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.test.withKeyDown
import net.sigmabeta.sage.pdf.DocumentRegionDecoderSource
import net.sigmabeta.sage.ui.pagestrip.StripDocument
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** A list of entries read as an app would: its place follows the strip, and Skip leaves an entry out. */
class ViewerDocumentListUiTest {
    /** Each entry's document: the first and the last entry are the same one. */
    private val documentOf = mapOf("opening" to 1, "broken" to 2, "reprise" to 1)

    private var place by mutableStateOf(DocumentListPlace(documentOf.keys.toList(), entryId = "opening"))

    /** What the strip reported: an entry and a Page of it. */
    private val reported = mutableListOf<Pair<Any, Int>>()

    /** Whether document 2 fails to open. */
    private var isBroken = true

    private fun ComposeUiTest.showList(): TestViewer = showViewer(PORTRAIT) { TestList(it) }

    @Composable
    private fun BoxScope.TestList(viewer: TestViewer) {
        val source = remember {
            DocumentRegionDecoderSource {
                viewer.opens += it.documentId
                if (it.documentId == 2L && isBroken) error("broken")
                GreyPages(PAGES_EACH)
            }
        }
        ViewerDocumentList(
            documents = place.openable.map {
                StripDocument(it, config(documentOf.getValue(it)), PAGES_EACH, GreyPages.ASPECT)
            },
            initialKey = place.entryId,
            initialPage = 0,
            source = source,
            controls = ViewerControlsState(),
            actionSink = viewer,
            onFocused = { key, page ->
                reported += key to page
                place = place.focusOn(key as String)
            },
            onSkip = { place = place.skip(it as String) },
            failure = FailedDocumentOptions(MESSAGE, RETRY, SKIP),
        )
    }

    private fun ComposeUiTest.press(key: Key) {
        onNodeWithTag(VIEWPORT).performKeyInput { pressKey(key) }
        settle()
    }

    /** The strip's own accessibility actions, by label. */
    private fun ComposeUiTest.stripActions(): Map<String, () -> Boolean> =
        onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.HorizontalScrollAxisRange))
            .fetchSemanticsNode().config.getOrNull(SemanticsActions.CustomActions).orEmpty()
            .associate { it.label to it.action }

    @Test
    fun `it says where it opened, and each entry it Turns into`() = runComposeUiTest {
        isBroken = false
        showList()
        assertEquals(listOf<Pair<Any, Int>>("opening" to 0), reported.distinct())

        repeat(4) { press(Key.PageDown) }

        // The same document again, and still a place of its own.
        assertEquals("reprise" to 0, reported.last())
        assertEquals("reprise", place.focused)
    }

    @Test
    fun `it starts at the entry it is given`() = runComposeUiTest {
        place = place.focusOn("reprise")
        showList()

        assertEquals<Pair<Any, Int>>("reprise" to 0, reported.first())
    }

    @Test
    fun `restored on another entry than the app's, it says which`() = runComposeUiTest {
        isBroken = false
        var registry by mutableStateOf(SaveableStateRegistry(null) { true })
        var isShown by mutableStateOf(true)
        showViewer(PORTRAIT) {
            CompositionLocalProvider(LocalSaveableStateRegistry provides registry) { if (isShown) TestList(it) }
        }
        repeat(2) { press(Key.PageDown) }
        assertEquals("broken", place.focused)

        // What a killed process leaves: the saved state, and an app back on the entry it started at.
        runOnIdle {
            registry = SaveableStateRegistry(registry.performSave()) { true }
            isShown = false
        }
        waitForIdle()
        runOnIdle {
            reported.clear()
            place = place.focusOn("opening")
            isShown = true
        }
        settle()

        assertEquals(listOf<Pair<Any, Int>>("broken" to 0), reported)
        assertEquals("broken", place.focused)
    }

    @Test
    fun `Skip on a failed document goes on to the next entry and leaves it out`() = runComposeUiTest {
        showList()
        repeat(2) { press(Key.PageDown) }

        onNodeWithText(SKIP).performClick()
        settle()

        assertEquals("reprise", place.focused)
        press(Key.PageUp)
        assertEquals("opening" to 1, reported.last())
    }

    @Test
    fun `leaving out an entry beside the reader keeps them where they are`() = runComposeUiTest {
        showList()
        press(Key.PageDown)
        reported.clear()

        runOnIdle { place = place.skip("broken") }
        settle()

        assertEquals("opening", place.focused)
        assertTrue(reported.all { it == "opening" to 1 }, "moved: $reported")
        press(Key.PageDown)
        assertEquals("reprise" to 0, reported.last())
    }

    @Test
    fun `S skips and R retries a failed document, and the Turn keys still Turn`() = runComposeUiTest {
        val viewer = showList()
        repeat(2) { press(Key.PageDown) }
        onNodeWithText(MESSAGE).assertExists()

        press(Key.R)
        assertEquals(2, viewer.opens.count { it == 2L })
        isBroken = false
        press(Key.R)
        onNodeWithText(MESSAGE).assertDoesNotExist()
        press(Key.PageDown)
        assertEquals("broken" to 1, reported.last())
        press(Key.S)
        assertEquals(documentOf.keys.toList(), place.openable, "S on a document that opened")
    }

    @Test
    fun `S skips a failed document, but not as part of a shortcut`() = runComposeUiTest {
        showList()
        press(Key.S)
        assertEquals(documentOf.keys.toList(), place.openable, "the reader is on another document")
        repeat(2) { press(Key.PageDown) }

        onNodeWithTag(VIEWPORT).performKeyInput { withKeyDown(Key.CtrlLeft) { pressKey(Key.S) } }
        settle()
        assertEquals("broken", place.focused)

        press(Key.S)
        assertEquals("reprise", place.focused)
    }

    @Test
    fun `the strip offers Retry and Skip to accessibility services only on a failed document`() = runComposeUiTest {
        showList()
        assertEquals(emptySet(), stripActions().keys)
        repeat(2) { press(Key.PageDown) }
        assertEquals(setOf(RETRY, SKIP), stripActions().keys)

        val skip = stripActions().getValue(SKIP)
        runOnIdle { skip() }
        settle()

        assertEquals("reprise", place.focused)
        assertEquals(emptySet(), stripActions().keys)
    }

    @Test
    fun `a tap beside the buttons brings the bars back and doesn't retry`() = runComposeUiTest {
        val viewer = showList()
        repeat(2) { press(Key.PageDown) }

        onNodeWithTag(VIEWPORT).performTouchInput { click(Offset(width / 2f, height / 4f)) }
        settle()

        assertEquals(1, viewer.sent<ViewerAction.ScreenTapped>().size)
        assertEquals(1, viewer.opens.count { it == 2L })
    }

    private companion object {
        const val PAGES_EACH = 2
        const val MESSAGE = "Kaputt"
        const val RETRY = "Nochmal"
        const val SKIP = "Weiter"
    }
}

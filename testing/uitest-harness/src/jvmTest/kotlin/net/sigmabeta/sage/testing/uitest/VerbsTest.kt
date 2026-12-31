package net.sigmabeta.sage.testing.uitest

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.clickable
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import net.sigmabeta.sage.appcomm.ActionSink
import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.components.ImageCardListModel
import net.sigmabeta.sage.components.ListModel
import net.sigmabeta.sage.components.NameCaptionListModel
import net.sigmabeta.sage.components.SectionHeaderListModel
import net.sigmabeta.sage.components.SingleTextListModel
import net.sigmabeta.sage.ui.composables.Content
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** Each verb, passing on a scene that has what it asks for and failing on one that does not. */
class VerbsTest {
    private val run = Run()
    private val sent = mutableListOf<SageAction>()
    private val sink = object : ActionSink {
        override fun sendAction(action: SageAction) {
            sent += action
        }
    }

    private data object Pressed : SageAction()

    private fun fails(content: @Composable () -> Unit, block: TestScreen.() -> Unit) {
        assertFailsWith<AssertionError> { run.host(content = content, block = block) }
    }

    @Composable
    private fun Rows(vararg models: ListModel) = LazyColumn(Modifier.testTag("rows")) {
        items(models.toList()) { it.Content(sink, false, Modifier, PaddingValues()) }
    }

    @Test
    fun clickByTextPressesTheNode() {
        var clicks = 0
        run.host(content = { ClickableText("press") { clicks++ } }) { click("press") }

        assertEquals(1, clicks)
        fails({ Text("other") }) { click("press") }
    }

    @Test
    fun clickByTagPressesANodeThatSomethingCovers() {
        var clicks = 0
        run.host(
            content = {
                Box {
                    Box(Modifier.size(40.dp).testTag("under").clickable { clicks++ })
                    Box(Modifier.size(40.dp).testTag("over").clickable { })
                }
            },
        ) { clickTag("under") }

        assertEquals(1, clicks)
        fails({ Text("other") }) { clickTag("under") }
    }

    @Test
    fun clickItemPicksTheRowByTypeWhenTwoRowsShowTheSameText() {
        val rows: @Composable () -> Unit = {
            Rows(SectionHeaderListModel("Same"), NameCaptionListModel(1L, "Same", "caption", Pressed))
        }
        run.host(content = rows) { clickItem<NameCaptionListModel>("Same") }

        assertEquals(listOf<SageAction>(Pressed), sent)
        fails(rows) { clickItem<NameCaptionListModel>("Other") }
    }

    @Test
    fun itemIsDisplayedOnlyWhenTypeAndEveryTextMatch() {
        val rows: @Composable () -> Unit = { Rows(NameCaptionListModel(1L, "Name", "caption", Pressed)) }
        run.host(content = rows) {
            assertItemDisplayed<NameCaptionListModel>("Name")
            assertItemDisplayed<NameCaptionListModel>("Name", "caption")
        }

        fails(rows) { assertItemDisplayed<NameCaptionListModel>("Name", "other") }
        fails(rows) { assertItemDisplayed<SingleTextListModel>("Name") }
    }

    @Test
    fun namedRowVerbsLookForTheirOwnRowType() {
        val shown: Map<String, SageUiTest.() -> Unit> = mapOf(
            "CtaListModel" to { assertCtaDisplayed("Same") },
            "EmptyStateListModel" to { assertEmptyStateDisplayed("Same") },
            "GridImageListModel" to { assertGridImageItemDisplayed("Same") },
            "IconNameListModel" to { assertIconNameItemDisplayed("Same") },
            "ImageCardListModel" to { assertImageCardItemDisplayed("Same") },
            "IconNameCaptionListModel" to { assertIconNameCaptionItemDisplayed("Same", "caption") },
            "NameCaptionListModel" to { assertNameCaptionItemDisplayed("Same", "caption") },
            "NameCaptionValueListModel" to { assertNameCaptionValueItemDisplayed("Same", "caption") },
            "SingleTextListModel" to { assertSingleTextItemDisplayed("Same") },
            "WideItemListModel" to { assertWideItemDisplayed("Same") },
        )
        val clicked: Map<String, SageUiTest.() -> Unit> = mapOf(
            "CtaListModel" to { clickCta("Same") },
            "GridImageListModel" to { clickGridImage("Same") },
            "IconNameCaptionListModel" to { clickIconNameCaptionItem("Same") },
            "ImageCardListModel" to { clickImageCard("Same") },
            "NameCaptionValueListModel" to { clickNameCaptionValueItem("Same") },
            "WideItemListModel" to { clickWideItem("Same") },
        )
        val clicks = mutableListOf<String>()
        val rows: @Composable (Set<String>) -> Unit = { tags ->
            Column {
                tags.forEach { tag ->
                    Column(Modifier.testTag(tag).clickable { clicks += tag }) {
                        Text("Same")
                        Text("caption")
                    }
                }
            }
        }

        run.host(content = { rows(shown.keys) }) {
            shown.values.forEach { it() }
            clicked.values.forEach { it() }
        }
        assertEquals(clicked.keys.toList(), clicks)
        shown.forEach { (tag, verb) -> fails({ rows(shown.keys - tag) }) { verb() } }
        clicked.forEach { (tag, verb) -> fails({ rows(shown.keys - tag) }) { verb() } }
    }

    @Test
    fun sectionHeaderBelowTheFoldIsScrolledTo() {
        val rows: @Composable () -> Unit = {
            Rows(
                *Array(FILLER) { NameCaptionListModel(it.toLong(), "Row $it", "caption", Pressed) },
                SectionHeaderListModel("Far away"),
            )
        }
        run.host(content = rows) { assertSectionHeader("Far away") }

        fails(rows) { assertSectionHeader("Row 1") }
        fails(rows) { assertSectionHeader("Missing") }
    }

    @Test
    fun scrollToTagBringsAnItemOnScreen() {
        val rows: @Composable () -> Unit = {
            LazyColumn {
                items(FILLER) { Box(Modifier.fillMaxWidth().height(60.dp)) }
                item { Text("Far away", Modifier.testTag("far")) }
            }
        }
        fails(rows) { assertDisplayed("Far away") }
        run.host(content = rows) {
            scrollToTag("far")
            assertDisplayed("Far away")
        }
        fails(rows) { scrollToTag("missing") }
    }

    @Test
    fun scrollToItemBringsARowOnScreen() {
        val rows: @Composable () -> Unit = {
            Rows(
                *Array(FILLER) { NameCaptionListModel(it.toLong(), "Row $it", "caption", Pressed) },
                NameCaptionListModel(FILLER.toLong(), "Far away", "caption", Pressed),
            )
        }
        run.host(content = rows) {
            scrollToItem<NameCaptionListModel>("Far away")
            assertItemDisplayed<NameCaptionListModel>("Far away")
        }
        fails(rows) { scrollToItem<NameCaptionListModel>("Missing") }
    }

    @Test
    fun titleAndTextAreDisplayed() {
        run.host(content = { Text("Title") }) {
            assertTitle("Title")
            assertDisplayed("Title")
        }
        fails({ Text("Title") }) { assertTitle("Other") }
        fails({ Text("Title") }) { assertDisplayed("Other") }
    }

    @Test
    fun contentDescriptionIsReadFromTheTaggedNode() {
        val icon: @Composable () -> Unit = {
            Box(Modifier.size(40.dp).testTag("icon").semantics { contentDescription = "Play" })
        }
        run.host(content = icon) { assertContentDescription("icon", "Play") }

        fails(icon) { assertContentDescription("icon", "Pause") }
        fails(icon) { assertContentDescription("other", "Play") }
    }

    @Test
    fun textInsideAMergedRowIsFound() {
        val row: @Composable () -> Unit = {
            Column(Modifier.clickable { }) {
                Text("one")
                Text("two")
            }
        }
        run.host(content = row) {
            assertTextInRow("two")
            assertTextNotInRow("three")
        }
        fails(row) { assertTextInRow("three") }
        fails(row) { assertTextNotInRow("two") }
    }

    @Test
    fun contentIsWaitedForAndWaitedOut() {
        var shown by mutableStateOf(false)
        run.host(content = { if (shown) Text("late") }) {
            Thread {
                Thread.sleep(LATE_MS)
                shown = true
            }.start()
            waitForContent("late")
            Thread {
                Thread.sleep(LATE_MS)
                shown = false
            }.start()
            waitForContentGone("late")
        }
    }

    private companion object {
        const val FILLER = 60
        const val LATE_MS = 100L
    }
}

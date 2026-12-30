package net.sigmabeta.sage.home

import net.sigmabeta.sage.appcomm.LCE
import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.components.ErrorStateListModel
import net.sigmabeta.sage.components.HorizontalScrollerListModel
import net.sigmabeta.sage.components.ListModel
import net.sigmabeta.sage.components.LoadingItemListModel
import net.sigmabeta.sage.components.LoadingType
import net.sigmabeta.sage.components.SectionHeaderListModel
import net.sigmabeta.sage.components.TitleBarModel
import net.sigmabeta.sage.list.ListState
import net.sigmabeta.sage.testing.FakeStringProvider
import net.sigmabeta.sage.ui.StringProvider
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class HomeSectionRenderingTest {
    @Test
    fun `module defaults`() {
        val module = MinimalModule(id = "plain", priority = 5)

        assertEquals("plain", module.id)
        assertEquals(5, module.priority)
        assertTrue(module.showHeader)
        assertFalse(module.singleItemAsCard)
        assertFalse(module.keepHeaderWhenEmpty)
        assertEquals(LoadingType.COVER, module.loadingType)
        assertEquals(6, module.loadingItemCount)
        assertEquals(Unit, module.onAction(SageAction.Noop))
    }

    @Test
    fun `section state defaults`() {
        val state = HomeSectionState(
            id = "plain",
            priority = 5,
            lce = LCE.Uninitialized,
        )

        assertTrue(state.showHeader)
        assertFalse(state.hasEmitted)
        assertFalse(state.singleItemAsCard)
        assertFalse(state.keepHeaderWhenEmpty)
        assertEquals(LoadingType.COVER, state.loadingType)
        assertEquals(6, state.loadingItemCount)
    }

    @Test
    fun `uninitialized renders nothing`() {
        val state = section(
            lce = LCE.Uninitialized,
            keepHeaderWhenEmpty = true,
        )

        assertEquals(emptyList(), state.toListItems())
    }

    @Test
    fun `default content with several items matches the sample rows`() {
        val content = items("a", "b")
        val state = section(
            id = "sample",
            lce = LCE.Content(HomeModuleSection("Continue", content)),
        )

        assertEquals(
            listOf(
                SectionHeaderListModel("Continue"),
                HorizontalScrollerListModel(
                    dataId = "home.sample.scroller".hashCode().toLong(),
                    scrollingItems = content,
                ),
            ),
            state.toListItems(),
        )
    }

    @Test
    fun `default content with one item is full width`() {
        val single = TestItem("a")
        val state = section(
            id = "sample",
            lce = LCE.Content(HomeModuleSection("Continue", items("a"))),
        )

        assertEquals(
            listOf(
                SectionHeaderListModel("Continue"),
                single,
            ),
            state.toListItems(),
        )
    }

    @Test
    fun `default content with no items renders nothing even with a summary`() {
        val state = section(
            id = "sample",
            lce = LCE.Content(
                HomeModuleSection(
                    title = "Continue",
                    items = items(),
                    summary = TestItem("summary"),
                ),
            ),
        )

        assertEquals(emptyList(), state.toListItems())
    }

    @Test
    fun `content without header omits the header`() {
        val content = items("a", "b")
        val state = section(
            id = "sample",
            lce = LCE.Content(HomeModuleSection("Continue", content)),
            showHeader = false,
        )

        assertEquals(
            listOf(
                HorizontalScrollerListModel(
                    dataId = "home.sample.scroller".hashCode().toLong(),
                    scrollingItems = content,
                ),
            ),
            state.toListItems(),
        )
    }

    @Test
    fun `summary sits between the header and the scroller`() {
        val summary = TestItem("summary")
        val content = items("a", "b")
        val state = section(
            id = "sample",
            lce = LCE.Content(HomeModuleSection("Continue", content, summary)),
        )

        assertEquals(
            listOf(
                SectionHeaderListModel("Continue"),
                summary,
                HorizontalScrollerListModel(
                    dataId = "home.sample.scroller".hashCode().toLong(),
                    scrollingItems = content,
                ),
            ),
            state.toListItems(),
        )
    }

    @Test
    fun `summary sits between the header and a single full width item`() {
        val summary = TestItem("summary")
        val single = TestItem("a")
        val state = section(
            id = "sample",
            lce = LCE.Content(HomeModuleSection("Continue", items("a"), summary)),
        )

        assertEquals(
            listOf(
                SectionHeaderListModel("Continue"),
                summary,
                single,
            ),
            state.toListItems(),
        )
    }

    @Test
    fun `keepHeaderWhenEmpty keeps header and summary`() {
        val summary = TestItem("summary")
        val state = section(
            id = "sample",
            lce = LCE.Content(HomeModuleSection("Continue", items(), summary)),
            keepHeaderWhenEmpty = true,
        )

        assertEquals(
            listOf(
                SectionHeaderListModel("Continue"),
                summary,
            ),
            state.toListItems(),
        )
    }

    @Test
    fun `keepHeaderWhenEmpty without summary keeps only the header`() {
        val state = section(
            id = "sample",
            lce = LCE.Content(HomeModuleSection("Continue", items())),
            keepHeaderWhenEmpty = true,
        )

        assertEquals(
            listOf(SectionHeaderListModel("Continue")),
            state.toListItems(),
        )
    }

    @Test
    fun `keepHeaderWhenEmpty without header or summary renders nothing`() {
        val state = section(
            id = "sample",
            lce = LCE.Content(HomeModuleSection("Continue", items())),
            showHeader = false,
            keepHeaderWhenEmpty = true,
        )

        assertEquals(emptyList(), state.toListItems())
    }

    @Test
    fun `keepHeaderWhenEmpty without header keeps the summary`() {
        val summary = TestItem("summary")
        val state = section(
            id = "sample",
            lce = LCE.Content(HomeModuleSection("Continue", items(), summary)),
            showHeader = false,
            keepHeaderWhenEmpty = true,
        )

        assertEquals(listOf(summary), state.toListItems())
    }

    @Test
    fun `singleItemAsCard wraps a single item in a scroller after header and summary`() {
        val summary = TestItem("summary")
        val content = items("a")
        val state = section(
            id = "sample",
            lce = LCE.Content(HomeModuleSection("Continue", content, summary)),
            singleItemAsCard = true,
        )

        assertEquals(
            listOf(
                SectionHeaderListModel("Continue"),
                summary,
                HorizontalScrollerListModel(
                    dataId = "home.sample.scroller".hashCode().toLong(),
                    scrollingItems = content,
                ),
            ),
            state.toListItems(),
        )
    }

    @Test
    fun `singleItemAsCard still renders nothing for no items by default`() {
        val state = section(
            id = "sample",
            lce = LCE.Content(HomeModuleSection("Continue", items())),
            singleItemAsCard = true,
        )

        assertEquals(emptyList(), state.toListItems())
    }

    @Test
    fun `singleItemAsCard with no items and keepHeaderWhenEmpty keeps the header`() {
        val state = section(
            id = "sample",
            lce = LCE.Content(HomeModuleSection("Continue", items())),
            singleItemAsCard = true,
            keepHeaderWhenEmpty = true,
        )

        assertEquals(
            listOf(SectionHeaderListModel("Continue")),
            state.toListItems(),
        )
    }

    @Test
    fun `singleItemAsCard with several items is the same scroller`() {
        val content = items("a", "b")
        val state = section(
            id = "sample",
            lce = LCE.Content(HomeModuleSection("Continue", content)),
            singleItemAsCard = true,
        )

        assertEquals(
            listOf(
                SectionHeaderListModel("Continue"),
                HorizontalScrollerListModel(
                    dataId = "home.sample.scroller".hashCode().toLong(),
                    scrollingItems = content,
                ),
            ),
            state.toListItems(),
        )
    }

    @Test
    fun `loading matches the sample rows`() {
        val state = section(
            id = "sample",
            lce = LCE.Loading("sample"),
            loadingType = LoadingType.COVER,
            loadingItemCount = 6,
        )

        val expectedItems: List<ListModel> = List(6) { index ->
            LoadingItemListModel(
                loadingType = LoadingType.COVER,
                loadOperationName = "home.sample.load",
                loadPositionOffset = index,
            )
        }
        val rows = state.toListItems()

        assertEquals(2, rows.size)
        assertEquals(
            LoadingItemListModel(
                loadingType = LoadingType.SECTION_HEADER,
                loadOperationName = "home.sample.load.section.header",
                loadPositionOffset = 0,
            ),
            rows.first(),
        )
        val scroller = assertIs<HorizontalScrollerListModel>(rows.last())
        assertEquals("home.sample.load.scroller".hashCode().toLong(), scroller.dataId)
        assertEquals(expectedItems, scroller.scrollingItems)
    }

    @Test
    fun `loading uses the section placeholder type and count`() {
        val state = section(
            id = "sample",
            lce = LCE.Loading("sample"),
            loadingType = LoadingType.TEXT_CAPTION,
            loadingItemCount = 2,
        )

        val rows = state.toListItems()
        val scroller = assertIs<HorizontalScrollerListModel>(rows.last())

        assertEquals(
            List(2) { index ->
                LoadingItemListModel(
                    loadingType = LoadingType.TEXT_CAPTION,
                    loadOperationName = "home.sample.load",
                    loadPositionOffset = index,
                )
            },
            scroller.scrollingItems.toList(),
        )
    }

    @Test
    fun `loading without header omits the header placeholder`() {
        val state = section(
            id = "sample",
            lce = LCE.Loading("sample"),
            showHeader = false,
        )

        val rows = state.toListItems()

        assertEquals(1, rows.size)
        assertIs<HorizontalScrollerListModel>(rows.single())
    }

    @Test
    fun `error renders one row for this module only`() {
        val failure = IllegalStateException("boom")
        val state = section(
            id = "sample",
            lce = LCE.Error("sample", failure),
        )

        val rows = state.toListItems()

        val error = assertIs<ErrorStateListModel>(rows.single())
        assertEquals("home.sample.load", error.failedOperationName)
        assertEquals("Failed to load data for home.sample.load.", error.errorString)
        assertEquals(failure, error.error)
    }

    @Test
    fun `one failing module keeps its loaded and loading neighbours`() {
        val failure = IllegalStateException("boom")
        val loadedItems = items("a", "b")
        val modules = listOf(
            TestModule(id = "loaded", priority = 0),
            TestModule(id = "broken", priority = 1),
            TestModule(id = "pending", priority = 2, loadingType = LoadingType.TEXT_CAPTION, loadingItemCount = 2),
        )
        val sections = modules.toSections()
            .withReport("loaded", LCE.Content(HomeModuleSection("Loaded", loadedItems)))
            .withReport("broken", LCE.Error("broken", failure))
            .withReport("pending", LCE.Loading("pending"))

        val rows = sections.flatMap { it.toListItems() }

        assertEquals(SectionHeaderListModel("Loaded"), rows[0])
        val loadedScroller = assertIs<HorizontalScrollerListModel>(rows[1])
        assertEquals(loadedItems, loadedScroller.scrollingItems)
        val error = assertIs<ErrorStateListModel>(rows[2])
        assertEquals("home.broken.load", error.failedOperationName)
        assertEquals(failure, error.error)
        assertEquals(
            LoadingItemListModel(
                loadingType = LoadingType.SECTION_HEADER,
                loadOperationName = "home.pending.load.section.header",
                loadPositionOffset = 0,
            ),
            rows[3],
        )
        val pendingScroller = assertIs<HorizontalScrollerListModel>(rows[4])
        assertEquals(2, pendingScroller.scrollingItems.size)
        assertEquals(5, rows.size)
    }

    @Test
    fun `rows across several sections have distinct dataIds`() {
        val summary = TestItem("summary")
        val sections = listOf(
            section(
                id = "loaded",
                lce = LCE.Content(
                    HomeModuleSection(
                        title = "Loaded",
                        items = items("a", "b"),
                        summary = summary,
                    ),
                ),
            ),
            section(
                id = "single",
                lce = LCE.Content(HomeModuleSection("Single", items("c"))),
            ),
            section(
                id = "empty-kept",
                lce = LCE.Content(HomeModuleSection("Empty kept", items(), TestItem("empty summary"))),
                keepHeaderWhenEmpty = true,
            ),
            section(
                id = "loading",
                lce = LCE.Loading("loading"),
                loadingType = LoadingType.TEXT_CAPTION,
                loadingItemCount = 2,
            ),
            section(
                id = "broken",
                lce = LCE.Error("broken", IllegalStateException("boom")),
            ),
        )

        val rows = sections.flatMap { it.toListItems() }
        val nested = rows.filterIsInstance<HorizontalScrollerListModel>()
            .flatMap { it.scrollingItems }
        val allIds = (rows + nested).map { it.dataId }

        assertEquals(allIds.size, allIds.toSet().size)
    }

    @Test
    fun `two sections with distinct titles and summaries render through toActual`() {
        val firstSummary = TestItem("first summary")
        val secondSummary = TestItem("second summary")
        val firstItems = items("a", "b")
        val sections = listOf(
            section(
                id = "first",
                lce = LCE.Content(HomeModuleSection("First", firstItems, firstSummary)),
            ),
            section(
                id = "second",
                lce = LCE.Content(HomeModuleSection("Second", items("c"), secondSummary)),
            ),
        )
        val state = object : ListState() {
            override fun title(stringProvider: StringProvider) = TitleBarModel()

            override fun toListItems(stringProvider: StringProvider): List<ListModel> =
                sections.flatMap { it.toListItems() }
        }

        val actual = state.toActual(FakeStringProvider.ids())
        val expected: List<ListModel> = listOf(
            SectionHeaderListModel("First"),
            firstSummary,
            HorizontalScrollerListModel(
                dataId = "home.first.scroller".hashCode().toLong(),
                scrollingItems = firstItems,
            ),
            SectionHeaderListModel("Second"),
            secondSummary,
            TestItem("c"),
        )

        assertEquals(expected, actual.listItems)
    }
}

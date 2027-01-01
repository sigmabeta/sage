package net.sigmabeta.sage.list

import kotlinx.collections.immutable.toImmutableList
import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.components.CtaListModel
import net.sigmabeta.sage.components.ErrorStateListModel
import net.sigmabeta.sage.components.HorizontalScrollerListModel
import net.sigmabeta.sage.components.ListModel
import net.sigmabeta.sage.components.LoadingItemListModel
import net.sigmabeta.sage.components.LoadingType
import net.sigmabeta.sage.components.TitleBarModel
import net.sigmabeta.sage.testing.FakeStringProvider
import net.sigmabeta.sage.ui.Icon
import net.sigmabeta.sage.ui.StringProvider
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

class ListRowsTest {
    @Test
    fun `loadingRows defaults to five inline square placeholders`() {
        val rows = loadingRows("items")

        assertEquals(
            List(5) { index ->
                LoadingItemListModel(
                    loadingType = LoadingType.SQUARE,
                    loadOperationName = "items",
                    loadPositionOffset = index,
                )
            },
            rows,
        )
    }

    @Test
    fun `loadingRows with header and horizontal scroller`() {
        val rows = loadingRows(
            operationName = "home.hero.load",
            loadingType = LoadingType.COVER,
            loadingItemCount = 3,
            loadingWithHeader = true,
            loadingHorizScrollable = true,
        )

        assertEquals(
            LoadingItemListModel(
                loadingType = LoadingType.SECTION_HEADER,
                loadOperationName = "home.hero.load.section.header",
                loadPositionOffset = 0,
            ),
            rows.first(),
        )
        val scroller = assertIs<HorizontalScrollerListModel>(rows.last())
        val expectedItems: List<ListModel> = List(3) { index ->
            LoadingItemListModel(
                loadingType = LoadingType.COVER,
                loadOperationName = "home.hero.load",
                loadPositionOffset = index,
            )
        }
        assertEquals(expectedItems, scroller.scrollingItems)
    }

    @Test
    fun `errorRows builds the standard single error row`() {
        val failure = IllegalStateException("boom")

        val rows = errorRows("home.hero.load", failure)

        val error = assertIs<ErrorStateListModel>(rows.single())
        assertEquals("home.hero.load", error.failedOperationName)
        assertEquals("Failed to load data for home.hero.load.", error.errorString)
        assertEquals(failure, error.error)
    }

    @Test
    fun `errorRows with a retry shows the app's message and then its Retry button`() {
        val failure = IllegalStateException("boom")

        val rows = errorRows(
            operationName = "library.songs",
            error = failure,
            message = "Your songs could not be read.",
            retryLabel = "Try again",
            retryAction = TestRetry,
        )

        assertEquals(
            listOf<ListModel>(
                ErrorStateListModel(
                    failedOperationName = "library.songs",
                    errorString = "Your songs could not be read.",
                    error = failure,
                ),
                CtaListModel(icon = Icon.Refresh, name = "Try again", clickAction = TestRetry),
            ),
            rows,
        )
    }

    @Test
    fun `ListState loading and error helpers keep the standard rows`() {
        val failure = IllegalStateException("boom")
        val state = object : ListState() {
            override fun title(stringProvider: StringProvider) = TitleBarModel()

            override fun toListItems(stringProvider: StringProvider): List<ListModel> =
                loading("home.hero.load", LoadingType.COVER, 3, true, true) +
                    error("home.hero.load", failure)
        }

        val rows = state.toListItems(FakeStringProvider.ids())
        val expected: List<ListModel> = listOf(
            LoadingItemListModel(
                loadingType = LoadingType.SECTION_HEADER,
                loadOperationName = "home.hero.load.section.header",
                loadPositionOffset = 0,
            ),
            HorizontalScrollerListModel(
                dataId = "home.hero.load.scroller".hashCode().toLong(),
                scrollingItems = List(3) { index ->
                    LoadingItemListModel(
                        loadingType = LoadingType.COVER,
                        loadOperationName = "home.hero.load",
                        loadPositionOffset = index,
                    )
                }.toImmutableList(),
            ),
            ErrorStateListModel(
                failedOperationName = "home.hero.load",
                errorString = "Failed to load data for home.hero.load.",
                error = failure,
            ),
        )

        assertEquals(expected, rows)
    }

    @Test
    fun `ListState loading with only an operation name uses the defaults`() {
        val state = object : ListState() {
            override fun title(stringProvider: StringProvider) = TitleBarModel()

            override fun toListItems(stringProvider: StringProvider): List<ListModel> =
                loading("items")
        }

        val rows = state.toListItems(FakeStringProvider.ids())
        val expected: List<ListModel> = List(5) { index ->
            LoadingItemListModel(
                loadingType = LoadingType.SQUARE,
                loadOperationName = "items",
                loadPositionOffset = index,
            )
        }

        assertEquals(expected, rows)
    }
}

private data object TestRetry : SageAction()

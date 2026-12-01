package net.sigmabeta.sage.list

import net.sigmabeta.sage.appcomm.LCE
import net.sigmabeta.sage.components.ListModel
import net.sigmabeta.sage.components.LoadingItemListModel
import net.sigmabeta.sage.components.NoopListModel

/**
 * The window's rows as list items, with a loader above or below them while that page is in flight.
 *
 * Empty while there are no rows, so the first page's loading, error and empty states are the
 * screen's own to render, and never sit beside a loader. The loaders are named
 * `<operationName>.load_previous` and `<operationName>.load_more`.
 *
 * No two items share a `dataId`: of the rows that map to one, the first is kept, and a loader gives
 * way to a row.
 *
 * @param row maps a row, given its index in the window; a [NoopListModel] leaves it out.
 */
fun <T> PagedWindow<T>.toListItems(
    pagination: PaginationType.Paginating,
    operationName: String,
    row: (index: Int, item: T) -> ListModel,
): List<ListModel> {
    val rows = (content as? LCE.Content)?.data.orEmpty()
        .mapIndexed(row)
        .filter { it !is NoopListModel }
        .distinctBy { it.dataId }
    if (rows.isEmpty()) return emptyList()

    fun loader(isLoading: Boolean, page: String): List<ListModel> = listOfNotNull(
        LoadingItemListModel(
            loadingType = pagination.loadingType,
            loadOperationName = "$operationName.$page",
            loadPositionOffset = 0,
        ).takeIf { isLoading && rows.none { row -> row.dataId == it.dataId } },
    )

    return loader(loadingPrevious, "load_previous") + rows + loader(loadingMore, "load_more")
}

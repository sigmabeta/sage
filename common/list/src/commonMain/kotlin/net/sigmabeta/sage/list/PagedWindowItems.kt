package net.sigmabeta.sage.list

import net.sigmabeta.sage.appcomm.LCE
import net.sigmabeta.sage.components.ListModel
import net.sigmabeta.sage.components.LoadingItemListModel

fun <T> PagedWindow<T>.toListItems(
    pagination: PaginationType.Paginating,
    operationName: String,
    row: (index: Int, item: T) -> ListModel,
): List<ListModel> {
    val rows = (content as? LCE.Content)?.data.orEmpty().mapIndexed(row)
    if (rows.isEmpty()) return emptyList()

    fun loader(name: String) = LoadingItemListModel(pagination.loadingType, "$operationName.$name", 0)

    return buildList {
        if (loadingPrevious) add(loader("load_previous"))
        addAll(rows)
        if (loadingMore) add(loader("load_more"))
    }
}

package net.sigmabeta.sage.list

import kotlinx.collections.immutable.toImmutableList
import net.sigmabeta.sage.components.ErrorStateListModel
import net.sigmabeta.sage.components.HorizontalScrollerListModel
import net.sigmabeta.sage.components.ListModel
import net.sigmabeta.sage.components.LoadingItemListModel
import net.sigmabeta.sage.components.LoadingType

/**
 * The standard loading rows for [operationName]: an optional section-header placeholder, then
 * [loadingItemCount] placeholders of [loadingType], either inline or inside a horizontal scroller.
 *
 * [checkForDupes] folds the scroller's own id back to its operation name, so the scroller and its
 * items stay keyed by [operationName] whatever the caller's operation names are.
 */
fun loadingRows(
    operationName: String,
    loadingType: LoadingType = LoadingType.SQUARE,
    loadingItemCount: Int = 5,
    loadingWithHeader: Boolean = false,
    loadingHorizScrollable: Boolean = false,
): List<ListModel> = if (loadingWithHeader) {
    listOf(
        LoadingItemListModel(
            loadingType = LoadingType.SECTION_HEADER,
            loadOperationName = "$operationName.section.header",
            loadPositionOffset = 0
        )
    )
} else {
    emptyList()
} + loadingItems(loadingHorizScrollable, loadingItemCount, loadingType, operationName)

private fun loadingItems(
    horizScrollable: Boolean,
    itemCount: Int,
    loadingType: LoadingType,
    operationName: String
) = if (horizScrollable) {
    listOf(
        HorizontalScrollerListModel(
            dataId = "$operationName.scroller".hashCode().toLong(),
            scrollingItems = subItems(itemCount, loadingType, operationName).toImmutableList()
        )
    )
} else {
    subItems(itemCount, loadingType, operationName)
}

private fun subItems(
    itemCount: Int,
    loadingType: LoadingType,
    operationName: String
) = List(itemCount) { index ->
    LoadingItemListModel(
        loadingType = loadingType,
        loadOperationName = operationName,
        loadPositionOffset = index
    )
}

/**
 * The standard single error row for [operationName], carrying [error].
 */
fun errorRows(operationName: String, error: Throwable) = listOf(
    ErrorStateListModel(
        failedOperationName = operationName,
        errorString = "Failed to load data for $operationName.",
        error = error
    )
)

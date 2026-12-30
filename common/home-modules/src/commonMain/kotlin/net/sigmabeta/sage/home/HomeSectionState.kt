package net.sigmabeta.sage.home

import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toImmutableList
import net.sigmabeta.sage.appcomm.LCE
import net.sigmabeta.sage.components.HorizontalScrollerListModel
import net.sigmabeta.sage.components.ListModel
import net.sigmabeta.sage.components.LoadingType
import net.sigmabeta.sage.components.SectionHeaderListModel
import net.sigmabeta.sage.list.errorRows
import net.sigmabeta.sage.list.loadingRows

/**
 * One module's slot: its stable identity, its priority, and the state it last published.
 *
 * [hasEmitted] is false until the module's flow has published at least one value for this plan.
 * It separates "this plan has not started yet" from a module that genuinely resolved to nothing
 * (both can hold [LCE.Uninitialized]), so a plan rebuild never looks like an empty screen.
 */
data class HomeSectionState(
    val id: String,
    val priority: Int,
    val lce: LCE<HomeModuleSection>,
    val showHeader: Boolean = true,
    val hasEmitted: Boolean = false,
    val singleItemAsCard: Boolean = false,
    val keepHeaderWhenEmpty: Boolean = false,
    val loadingType: LoadingType = LoadingType.COVER,
    val loadingItemCount: Int = DEFAULT_HOME_LOADING_ITEM_COUNT,
)

internal const val DEFAULT_HOME_LOADING_ITEM_COUNT = 6

/** The load operation name shared by a module's states and its section's loading and error rows. */
internal fun homeLoadOperation(id: String): String = "home.$id.load"

/**
 * The rows for this section alone.
 *
 * An app may apply its own ordering or visibility policy across sections before calling this, and
 * concatenate the result. Uninitialized renders nothing; Loading shows the header placeholder and
 * horizontally scrolling placeholders; Error shows one row for this module only.
 */
fun HomeSectionState.toListItems(): List<ListModel> = when (val section = lce) {
    LCE.Uninitialized -> emptyList()

    is LCE.Loading -> loadingRows(
        operationName = homeLoadOperation(id),
        loadingType = loadingType,
        loadingItemCount = loadingItemCount,
        loadingWithHeader = showHeader,
        loadingHorizScrollable = true,
    )

    is LCE.Error -> errorRows(homeLoadOperation(id), section.error)

    is LCE.Content -> contentRows(section.data)
}

private fun HomeSectionState.contentRows(data: HomeModuleSection): List<ListModel> {
    val header: List<ListModel> = if (showHeader) {
        listOf(SectionHeaderListModel(data.title))
    } else {
        emptyList()
    }
    val summary: List<ListModel> = listOfNotNull(data.summary)
    val leading = header + summary

    return when (data.items.size) {
        // A module that resolved to nothing leaves no bare heading or summary behind unless it
        // explicitly asked to keep its header.
        0 -> if (keepHeaderWhenEmpty) leading else emptyList()

        // A lone item takes the full screen width unless the module asks for a card scroller.
        1 -> if (singleItemAsCard) leading + scroller(data.items) else leading + data.items

        else -> leading + scroller(data.items)
    }
}

private fun HomeSectionState.scroller(items: ImmutableList<ListModel>): HorizontalScrollerListModel =
    HorizontalScrollerListModel(
        dataId = "home.$id.scroller".hashCode().toLong(),
        scrollingItems = items,
    )

/** The initial slot of each of these modules, sorted by priority (stable for equal priorities). */
fun Iterable<HomeModule>.toSections(): ImmutableList<HomeSectionState> =
    sortedBy { it.priority }.map {
        HomeSectionState(
            id = it.id,
            priority = it.priority,
            lce = LCE.Uninitialized,
            showHeader = it.showHeader,
            singleItemAsCard = it.singleItemAsCard,
            keepHeaderWhenEmpty = it.keepHeaderWhenEmpty,
            loadingType = it.loadingType,
            loadingItemCount = it.loadingItemCount,
        )
    }.toImmutableList()

/**
 * This section list with the slot for [id] patched to [lce] and marked as having emitted.
 *
 * Matches by [id] only. An app that rebuilds its plan with the same ids must drop late reports
 * from cancelled collectors itself (for example with a plan generation check), or a stale collector
 * can overwrite a slot in the new plan.
 */
fun ImmutableList<HomeSectionState>.withReport(
    id: String,
    lce: LCE<HomeModuleSection>,
): ImmutableList<HomeSectionState> = map { section ->
    if (section.id == id) {
        section.copy(lce = lce, hasEmitted = true)
    } else {
        section
    }
}.toImmutableList()

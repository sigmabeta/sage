package net.sigmabeta.sage.home

import kotlinx.collections.immutable.ImmutableList
import kotlinx.coroutines.flow.Flow
import net.sigmabeta.sage.appcomm.LCE
import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.components.ListModel
import net.sigmabeta.sage.components.LoadingType

/**
 * One pluggable row of the Home screen.
 *
 * A screen collects every module's [state] flow in parallel and patches the corresponding slot in
 * its section list with [withReport], so rows appear independently as their data arrives.
 *
 * All sections' rows share one screen, and the list state rejects duplicate dataIds by replacing
 * the whole screen with an error. Module [id]s must be unique within a plan because the id keys the
 * section slot, its loading operation and its scroller. Section titles (a section header's dataId
 * is the title's hash), summary rows and lone full-width items must also have dataIds unique across
 * sections, not only within their own section.
 *
 * **Keep [state] cheap.** Home collects every module's flow when the screen opens, so a row must
 * not pull the whole catalog and filter or shuffle it in memory. Push the filter, limit, and any
 * random pick down into a bounded repository query.
 */
interface HomeModule {
    /** Stable identity used to key the section's state slot and loading operation. */
    val id: String

    /** Lower values render earlier on screen. */
    val priority: Int

    /**
     * Whether to prepend a section header above the module's items. Defaults to true; override to
     * false for modules whose content already carries its own heading.
     */
    val showHeader: Boolean
        get() = true

    /**
     * Whether a single item is wrapped in a horizontal scroller instead of taking the full screen
     * width. Defaults to false so a lone item (such as a hero card) can stand alone.
     */
    val singleItemAsCard: Boolean
        get() = false

    /**
     * Whether a module with no items keeps its header (and summary, if it has one) on screen.
     * Defaults to false so a module that resolved to nothing leaves no bare heading behind.
     */
    val keepHeaderWhenEmpty: Boolean
        get() = false

    /** Placeholder shape used while [state] is loading. Defaults to [LoadingType.COVER]. */
    val loadingType: LoadingType
        get() = LoadingType.COVER

    /** Number of placeholders shown while [state] is loading. Defaults to 6. */
    val loadingItemCount: Int
        get() = DEFAULT_HOME_LOADING_ITEM_COUNT

    fun state(): Flow<LCE<HomeModuleSection>>

    /**
     * Hears every action the Home screen handles, after the screen's own handling. A module whose
     * items report when they enter or leave the screen can use this to skip updates nobody can
     * see. Ignores everything by default.
     */
    fun onAction(action: SageAction) = Unit
}

/**
 * A module's resolved row: the visible title, the pre-built items that go inside it, and an
 * optional [summary] row shown between the header and the scroller.
 *
 * All sections' rows share one screen, so [title] must be distinct across sections (a section
 * header's dataId is the title's hash), and [summary] and a lone full-width item must have dataIds
 * unique across sections, or the list state replaces the whole screen with an error. Modules build
 * the [ListModel]s (image, aspect ratio, click action); [toListItems] prepends the section header
 * and wraps multi-item rows in a horizontal scroller.
 */
data class HomeModuleSection(
    val title: String,
    val items: ImmutableList<ListModel>,
    val summary: ListModel? = null,
)

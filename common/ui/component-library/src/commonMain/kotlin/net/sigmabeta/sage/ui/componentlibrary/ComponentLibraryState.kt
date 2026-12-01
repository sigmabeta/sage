package net.sigmabeta.sage.ui.componentlibrary

import net.sigmabeta.sage.components.ListModel
import net.sigmabeta.sage.components.TitleBarModel
import net.sigmabeta.sage.list.ListState
import net.sigmabeta.sage.ui.StringProvider

/**
 * The gallery as a screen state: the catalog for [config], followed by the app's own rows.
 *
 * The column type follows [ComponentLibraryConfig.layout]; the items are exactly
 * `componentLibraryItems(config, extraRowsOf(stringProvider))`.
 *
 * @property titleOf The screen's title bar, built from the string provider of the ViewModel.
 * @property extraRowsOf The app's own rows, shown under the catalog's "App rows" header. Give them
 *   `dataId`s from [componentLibraryExtraId]. The default shows no such section.
 *
 * Both are functions, and a data class compares them by reference: keep one instance in a property
 * and pass it every time (`copy` does), rather than writing a new lambda per state.
 */
data class ComponentLibraryState(
    val config: ComponentLibraryConfig = ComponentLibraryConfig(),
    val titleOf: (StringProvider) -> TitleBarModel,
    val extraRowsOf: (StringProvider) -> List<ListModel> = NO_EXTRA_ROWS,
) : ListState() {
    override val columnType = config.layout.columnType

    override fun title(stringProvider: StringProvider): TitleBarModel = titleOf(stringProvider)

    override fun toListItems(stringProvider: StringProvider): List<ListModel> =
        componentLibraryItems(config, extraSamples = extraRowsOf(stringProvider))

    private companion object {
        val NO_EXTRA_ROWS: (StringProvider) -> List<ListModel> = { emptyList() }
    }
}

package net.sigmabeta.sage.ui.library

import net.sigmabeta.sage.components.ListModel
import net.sigmabeta.sage.library.screens.ScanEntryListModel
import net.sigmabeta.sage.library.screens.ScanStatusCardListModel
import net.sigmabeta.sage.ui.composables.ListModelContent
import net.sigmabeta.sage.ui.composables.SageRenderers

/**
 * The renderer of this module's own rows, the scan card and the entries on it, or null for any other [model]. Without
 * it the card is blank, so an app that shows the card on Home calls this from its [SageRenderers.contentFor]:
 *
 * ```kotlin
 * SageRenderers(contentFor = { model -> libraryContentFor(model) ?: appContentFor(model) })
 * ```
 */
fun libraryContentFor(model: ListModel): ListModelContent? = when (model) {
    is ScanStatusCardListModel -> { _, sink, _, modifier, padding ->
        ScanStatusCard(model = model, actionSink = sink, modifier = modifier, padding = padding)
    }

    is ScanEntryListModel -> { _, sink, _, modifier, padding ->
        ScanEntryTile(model = model, actionSink = sink, modifier = modifier, padding = padding)
    }

    else -> null
}

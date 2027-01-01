package net.sigmabeta.sage.ui.tabshell

import cafe.adriel.voyager.core.screen.Screen
import net.sigmabeta.sage.list.WidthClass

/**
 * A screen that names the list pane it shows when wide.
 *
 * Two screens whose [listPaneKey] is equal swap without a slide at
 * [net.sigmabeta.sage.list.WidthClass.EXPANDED] on push, pop and browser Back and Forward, so the
 * list pane looks still while the screen changes.
 */
interface SharedListPaneScreen {
    /** Equal on two screens that show the same list pane when wide. */
    val listPaneKey: String
}

/** Whether changing from [from] to [to] swaps the same list pane without a slide. */
internal fun sharedListPaneSwap(from: Screen?, to: Screen?, widthClass: WidthClass): Boolean {
    val fromKey = (from as? SharedListPaneScreen)?.listPaneKey
    val toKey = (to as? SharedListPaneScreen)?.listPaneKey
    return widthClass == WidthClass.EXPANDED && from != null && to != null &&
        from !== to && fromKey != null && fromKey == toKey
}

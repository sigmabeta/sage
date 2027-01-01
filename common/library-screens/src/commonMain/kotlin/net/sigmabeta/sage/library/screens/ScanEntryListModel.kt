package net.sigmabeta.sage.library.screens

import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.components.ListModel
import net.sigmabeta.sage.components.RowImageShape
import net.sigmabeta.sage.images.SourceInfo
import net.sigmabeta.sage.library.scan.LibraryScanChangeKind
import net.sigmabeta.sage.ui.Icon

/**
 * An entry of the library that a scan changed, as it stands on the scan card's shelf: a picture with a mark for what
 * happened to it, over its name.
 *
 * @property dataId The change's position in the scan, which stays the same while newer ones arrive before it. It is
 *   unique on the shelf only.
 * @property caption The app's line about the change. Only the entry of a scan that changed nothing else has room for
 *   it.
 * @property kindLabel What happened to the entry, for a screen reader: "Added".
 * @property newest Raises the picture: the change a running scan made last.
 * @property clickAction Opens the entry. With [SageAction.Noop], as a removed one has, the entry takes no tap, and one
 *   on it is a tap on the card.
 */
data class ScanEntryListModel(
    override val dataId: Long,
    val name: String,
    val caption: String,
    val kind: LibraryScanChangeKind,
    val kindLabel: String,
    val sourceInfo: SourceInfo,
    val imagePlaceholder: Icon,
    val imageShape: RowImageShape = RowImageShape.CIRCLE,
    val newest: Boolean = false,
    val clickAction: SageAction = SageAction.Noop,
) : ListModel() {
    override val columns: Int = 1
}

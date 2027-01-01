package net.sigmabeta.sage.ui.library

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import net.sigmabeta.sage.appcomm.ActionSink
import net.sigmabeta.sage.appcomm.SageAction
import net.sigmabeta.sage.components.RowImageShape
import net.sigmabeta.sage.images.SourceInfo
import net.sigmabeta.sage.library.scan.LibraryScanChangeKind
import net.sigmabeta.sage.library.screens.ScanCardCount
import net.sigmabeta.sage.library.screens.ScanCardLine
import net.sigmabeta.sage.library.screens.ScanCardStatus
import net.sigmabeta.sage.library.screens.ScanEntryListModel
import net.sigmabeta.sage.library.screens.ScanStatusAction
import net.sigmabeta.sage.library.screens.ScanStatusCardListModel
import net.sigmabeta.sage.ui.Icon
import net.sigmabeta.sage.ui.composables.Content

internal const val CARD = "ScanStatusCardListModel"
internal const val ENTRY = "ScanEntryListModel"
internal const val SCANNING = "Scanning library"
internal const val COMPLETE = "Scan complete"
internal const val FAILED = "Scan failed"
internal const val REASON = "Two folders overlap."
internal const val OPEN = "Open Scan status"
internal const val DISMISS = "Dismiss"

/** A phone's Home, less its margins. */
internal val PHONE_CARD_WIDTH = 380.dp

/** The card as Home draws it. */
@Composable
internal fun ScanCard(card: ScanStatusCardListModel, actionSink: ActionSink, width: Dp = PHONE_CARD_WIDTH) =
    LibraryTheme {
        Box(Modifier.width(width)) { card.Content(actionSink, debug = false, mod = Modifier, pad = PaddingValues()) }
    }

internal fun runningCard(vararg entries: ScanEntryListModel) = ScanStatusCardListModel(
    status = ScanCardStatus.SCANNING,
    title = SCANNING,
    line = ScanCardLine.Reading("Atlases", "europe.pdf"),
    entries = entries.toList().toImmutableList(),
    openAction = ScanStatusAction.CardOpened,
    clickLabel = OPEN,
)

internal fun completeCard(vararg entries: ScanEntryListModel) = ScanStatusCardListModel(
    status = ScanCardStatus.COMPLETE,
    title = COMPLETE,
    line = ScanCardLine.Counts(persistentListOf(ScanCardCount("12", "Books"), ScanCardCount("240", "Pages"))),
    entries = entries.toList().toImmutableList(),
    dismissAction = ScanStatusAction.CardDismissed,
    clickLabel = DISMISS,
)

internal fun failedCard() = ScanStatusCardListModel(
    status = ScanCardStatus.FAILED,
    title = FAILED,
    line = ScanCardLine.Message(REASON),
    dismissAction = ScanStatusAction.CardDismissed,
    clickLabel = DISMISS,
)

internal fun entry(
    id: Long,
    name: String,
    kind: LibraryScanChangeKind = LibraryScanChangeKind.ADDED,
    shape: RowImageShape = RowImageShape.PAGE,
    newest: Boolean = false,
) = ScanEntryListModel(
    dataId = id,
    name = name,
    caption = kind.label(),
    kind = kind,
    kindLabel = kind.label(),
    sourceInfo = SourceInfo(info = null),
    imagePlaceholder = Icon.Description,
    imageShape = shape,
    newest = newest,
    clickAction = if (kind == LibraryScanChangeKind.REMOVED) SageAction.Noop else ScanStatusAction.EntryClicked(id),
)

private fun LibraryScanChangeKind.label() = name.lowercase().replaceFirstChar { it.uppercase() }

/** Books 1 to [count], newest first, as the card's model has them. */
internal fun books(count: Int): Array<ScanEntryListModel> = books(1..count)

/** The books with these numbers, newest first. Only the first can be the [newest]. */
internal fun books(numbers: IntRange, newest: Boolean = false): Array<ScanEntryListModel> = numbers.reversed()
    .map { entry(it.toLong(), "Book $it", newest = newest && it == numbers.last) }
    .toTypedArray()

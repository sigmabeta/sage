package net.sigmabeta.sage.ui.library

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toImmutableList
import net.sigmabeta.sage.appcomm.ActionSink
import net.sigmabeta.sage.components.HorizontalScrollerListModel
import net.sigmabeta.sage.components.RowImageShape
import net.sigmabeta.sage.library.screens.ScanCardStatus
import net.sigmabeta.sage.library.screens.ScanEntryListModel
import net.sigmabeta.sage.library.screens.ScanStatusCardListModel
import net.sigmabeta.sage.ui.composables.Content
import net.sigmabeta.sage.ui.composables.HorizontalScroller

/**
 * The entries a scan changed, standing in a row that scrolls to the card's side edges. A finished scan's only entry
 * lies across the card instead, where its name has more room.
 */
@Composable
internal fun ColumnScope.ScanCardShelf(
    model: ScanStatusCardListModel,
    cardWidth: Dp,
    motion: ScanCardMotion,
    actionSink: ActionSink,
) {
    val current = Shelf(
        scanId = model.scanId,
        entries = model.entries,
        // Not while the scan runs, or the layout would change when it finds a second one.
        isSingle = model.entries.size == 1 && model.status == ScanCardStatus.COMPLETE,
    )
    // The entries are gone from the model at once, but still have to fade out.
    val last = remember { LastShelf(current) }
    if (current.entries.isNotEmpty()) last.shelf = current

    AnimatedVisibility(visible = current.entries.isNotEmpty(), enter = motion.grow(), exit = motion.shrink()) {
        AnimatedContent(
            targetState = last.shelf,
            contentKey = { it.isSingle },
            transitionSpec = { motion.crossfade() },
            label = "ScanCardShelf.layout",
            modifier = Modifier.padding(top = SHELF_TOP_GAP),
        ) { shelf ->
            val isLeaving = shelf.isSingle != last.shelf.isSingle
            Box(if (isLeaving) Modifier.clearAndSetSemantics { } else Modifier) {
                ShelfEntries(shelf, cardWidth, actionSink)
            }
        }
    }
}

@Composable
private fun ShelfEntries(shelf: Shelf, cardWidth: Dp, actionSink: ActionSink) {
    if (shelf.isSingle) {
        CompositionLocalProvider(LocalScanEntryLayout provides rememberLayout(shelf.entries, cardWidth, true)) {
            shelf.entries.single().Content(actionSink, debug = false, mod = Modifier, pad = PaddingValues())
        }
    } else {
        // Another scan's entries are others with the same ids, so they get a row of their own, at its start.
        key(shelf.scanId) { ShelfRow(shelf.entries, cardWidth, actionSink) }
    }
}

@Composable
private fun ShelfRow(entries: ImmutableList<ScanEntryListModel>, cardWidth: Dp, actionSink: ActionSink) {
    val listState = rememberLazyListState()
    val shown = rememberShownEntries(entries, listState)
    CompositionLocalProvider(LocalScanEntryLayout provides rememberLayout(shown, cardWidth, false)) {
        HorizontalScroller(
            model = remember(shown) { HorizontalScrollerListModel(SHELF_ID, shown) },
            actionSink = actionSink,
            showDebug = false,
            modifier = Modifier,
            padding = PaddingValues(horizontal = CARD_PADDING),
            listState = listState,
        )
    }
}

/**
 * [current] while the row is at its start, and the entries it had there once the user has scrolled it. The model lets
 * go of old entries as new ones arrive, and a lazy row whose first visible entry is gone shows others in its place.
 */
@Composable
private fun rememberShownEntries(
    current: ImmutableList<ScanEntryListModel>,
    listState: LazyListState,
): ImmutableList<ScanEntryListModel> {
    val isAtStart by remember(listState) {
        derivedStateOf { listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset == 0 }
    }
    val last = remember { LastEntries(current) }
    val shown = remember(current, isAtStart) { if (isAtStart) current else last.entries.heldDuring(current) }
    last.entries = shown
    return shown
}

/** The same entries as they are in [current], or no longer the newest if they have gone from it. */
private fun ImmutableList<ScanEntryListModel>.heldDuring(
    current: ImmutableList<ScanEntryListModel>,
): ImmutableList<ScanEntryListModel> {
    val currentById = current.associateBy { it.dataId }
    return map { currentById[it.dataId] ?: it.copy(newest = false) }.toImmutableList()
}

@Composable
private fun rememberLayout(
    entries: ImmutableList<ScanEntryListModel>,
    cardWidth: Dp,
    isSingle: Boolean,
): ScanEntryLayout {
    val fontScale = LocalDensity.current.fontScale
    val shape = entries.first().imageShape
    return remember(cardWidth, fontScale, entries.size, shape, isSingle) {
        scanEntryLayout(cardWidth, fontScale, entries.size, shape, isSingle)
    }
}

private data class Shelf(val scanId: Long, val entries: ImmutableList<ScanEntryListModel>, val isSingle: Boolean)

/** Plain memory: only the composition that writes it reads it. */
private class LastShelf(var shelf: Shelf)

/** As [LastShelf]. */
private class LastEntries(var entries: ImmutableList<ScanEntryListModel>)

/** The sizes an entry is drawn at. All entries of a card share them, so they come from the card, not the model. */
internal data class ScanEntryLayout(
    val page: DpSize,
    val circle: Dp,
    val width: Dp,
    /** Lies across the card, beside its name and caption. */
    val isSingle: Boolean,
)

/** An entry outside a card, in a gallery say, has a phone's sizes. */
internal val LocalScanEntryLayout = compositionLocalOf {
    ScanEntryLayout(NARROW_PAGE, NARROW_CIRCLE, NARROW_ENTRY_WIDTH, isSingle = false)
}

internal fun scanEntryLayout(
    cardWidth: Dp,
    fontScale: Float,
    count: Int,
    shape: RowImageShape,
    isSingle: Boolean,
): ScanEntryLayout {
    val isWide = cardWidth >= WIDE_CARD_MIN_WIDTH
    val baseWidth = if (isWide) WIDE_ENTRY_WIDTH else NARROW_ENTRY_WIDTH
    val page = if (isWide) WIDE_PAGE else NARROW_PAGE
    val circle = if (isWide) WIDE_CIRCLE else NARROW_CIRCLE
    return ScanEntryLayout(
        page = page,
        circle = circle,
        width = shelfEntryWidth(
            cardWidth = cardWidth,
            entryWidth = (baseWidth * fontScale).coerceIn(baseWidth, MAX_ENTRY_WIDTH),
            pictureWidth = if (shape == RowImageShape.PAGE) page.width else circle,
            count = count,
            allowed = baseWidth..MAX_ENTRY_WIDTH,
        ),
        isSingle = isSingle,
    )
}

/**
 * [entryWidth], or another in [allowed] when [count] entries overflow the card and its edge doesn't clearly cut one.
 * The edge has to leave a good part of an entry, go through its picture, which is narrower and in its middle, and leave
 * a third of that. Otherwise the entries are widened until the edge cuts one in half, so that the row is seen to go on,
 * or narrowed if that would make them too wide.
 */
internal fun shelfEntryWidth(
    cardWidth: Dp,
    entryWidth: Dp,
    pictureWidth: Dp,
    count: Int,
    allowed: ClosedRange<Dp>,
): Dp {
    val step = entryWidth + SHELF_ENTRY_GAP
    val overflows = CARD_PADDING + step * count - SHELF_ENTRY_GAP + CARD_PADDING > cardWidth
    val space = cardWidth - CARD_PADDING
    val whole = (space / step).toInt()
    val cut = space - step * whole
    val cutFraction = cut / entryWidth
    val pictureFraction = (cut - (entryWidth - pictureWidth) / 2) / pictureWidth
    val wholeWhenWidened = when {
        !overflows -> null
        cutFraction < MIN_CUT_FRACTION || pictureFraction < MIN_PICTURE_FRACTION -> whole - 1
        cutFraction > MAX_CUT_FRACTION || pictureFraction > MAX_PICTURE_FRACTION -> whole
        else -> null
    } ?: return entryWidth
    return listOf(wholeWhenWidened, wholeWhenWidened + 1)
        .filter { it > 0 }
        .map { wholeEntries -> (space - SHELF_ENTRY_GAP * wholeEntries) / (wholeEntries + HALF) }
        .firstOrNull { it in allowed }
        ?: entryWidth
}

// Unique within the card, which is all it is used for.
private const val SHELF_ID = 0L

private const val MIN_CUT_FRACTION = 0.25f
private const val MAX_CUT_FRACTION = 0.8f
private const val MIN_PICTURE_FRACTION = 1 / 3f
private const val MAX_PICTURE_FRACTION = 0.95f
private const val HALF = 0.5f

private val WIDE_CARD_MIN_WIDTH = 600.dp
private val NARROW_PAGE = DpSize(width = 60.dp, height = 80.dp)
private val WIDE_PAGE = DpSize(width = 72.dp, height = 96.dp)
private val NARROW_CIRCLE = 72.dp
private val WIDE_CIRCLE = 88.dp
private val NARROW_ENTRY_WIDTH = 88.dp
private val WIDE_ENTRY_WIDTH = 104.dp
private val MAX_ENTRY_WIDTH = 140.dp
private val SHELF_TOP_GAP = 12.dp

/** What [HorizontalScroller] leaves between its items. */
private val SHELF_ENTRY_GAP = 8.dp

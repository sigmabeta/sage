package net.sigmabeta.sage.ui.library

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import kotlinx.collections.immutable.ImmutableList
import net.sigmabeta.sage.appcomm.ActionSink
import net.sigmabeta.sage.components.HorizontalScrollerListModel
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
    val fontScale = LocalDensity.current.fontScale
    val layout = remember(cardWidth, fontScale, shelf.entries.size, shelf.isSingle) {
        scanEntryLayout(cardWidth, fontScale, shelf.entries.size, shelf.isSingle)
    }
    CompositionLocalProvider(LocalScanEntryLayout provides layout) {
        if (shelf.isSingle) {
            shelf.entries.single().Content(actionSink, debug = false, mod = Modifier, pad = PaddingValues())
        } else {
            HorizontalScroller(
                model = remember(shelf.entries) { HorizontalScrollerListModel(SHELF_ID, shelf.entries) },
                actionSink = actionSink,
                showDebug = false,
                modifier = Modifier,
                padding = PaddingValues(horizontal = CARD_PADDING),
            )
        }
    }
}

private data class Shelf(val entries: ImmutableList<ScanEntryListModel>, val isSingle: Boolean)

/** Plain memory: only the composition that writes it reads it. */
private class LastShelf(var shelf: Shelf)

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

internal fun scanEntryLayout(cardWidth: Dp, fontScale: Float, count: Int, isSingle: Boolean): ScanEntryLayout {
    val isWide = cardWidth >= WIDE_CARD_MIN_WIDTH
    val baseWidth = if (isWide) WIDE_ENTRY_WIDTH else NARROW_ENTRY_WIDTH
    return ScanEntryLayout(
        page = if (isWide) WIDE_PAGE else NARROW_PAGE,
        circle = if (isWide) WIDE_CIRCLE else NARROW_CIRCLE,
        width = shelfEntryWidth(
            cardWidth = cardWidth,
            entryWidth = (baseWidth * fontScale).coerceIn(baseWidth, MAX_ENTRY_WIDTH),
            count = count,
        ),
        isSingle = isSingle,
    )
}

/**
 * [entryWidth], or a little more when [count] entries overflow the card and its edge would fall between two of them, or
 * show one almost whole. Then it cuts an entry in half, so that the row is seen to go on.
 */
internal fun shelfEntryWidth(cardWidth: Dp, entryWidth: Dp, count: Int): Dp {
    val step = entryWidth + SHELF_ENTRY_GAP
    val overflows = CARD_PADDING + step * count - SHELF_ENTRY_GAP + CARD_PADDING > cardWidth
    val space = cardWidth - CARD_PADDING
    val whole = (space / step).toInt()
    val cutFraction = (space - step * whole) / entryWidth
    val wholeWhenWidened = when {
        cutFraction < MIN_CUT_FRACTION -> whole - 1
        cutFraction > MAX_CUT_FRACTION -> whole
        else -> 0
    }
    return if (overflows && wholeWhenWidened > 0) {
        (space - SHELF_ENTRY_GAP * wholeWhenWidened) / (wholeWhenWidened + HALF)
    } else {
        entryWidth
    }
}

// Unique within the card, which is all it is used for.
private const val SHELF_ID = 0L

private const val MIN_CUT_FRACTION = 0.25f
private const val MAX_CUT_FRACTION = 0.8f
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

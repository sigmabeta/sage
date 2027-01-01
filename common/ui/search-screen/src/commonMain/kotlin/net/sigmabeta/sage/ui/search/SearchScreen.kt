package net.sigmabeta.sage.ui.search

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.add
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.collections.immutable.ImmutableList
import net.sigmabeta.sage.appcomm.ActionSink
import net.sigmabeta.sage.components.ListModel
import net.sigmabeta.sage.ui.composables.Content
import net.sigmabeta.sage.ui.composables.KeepStartOnPrepend
import net.sigmabeta.sage.ui.composables.animatedRowModifier
import net.sigmabeta.sage.ui.composables.asPrependState
import net.sigmabeta.sage.ui.composables.watchPresses
import net.sigmabeta.sage.ui.list.LocalListBottomInset
import net.sigmabeta.sage.ui.list.LocalListSideInsets
import net.sigmabeta.sage.ui.list.navigationBarBottomInset
import net.sigmabeta.sage.ui.list.rememberConsumedWindowInsets
import net.sigmabeta.sage.ui.navscaffold.SCREEN_SIDE_MARGIN

internal const val SEARCH_GRID_TAG = "search-grid"
internal const val SEARCH_SCRIM_TAG = "search-scrim"

private val BelowSearchBar = 96.dp
private val FieldTopGap = 16.dp
private val GridMinCellWidth = 160.dp
private val GridSpacing = 8.dp

/**
 * The search screen: one adaptive grid of [listItems] with the [SearchField] and a status-bar scrim
 * overlaid on top.
 *
 * Models with no column count, or fewer than one, span the whole grid (rows and headers); the rest
 * take as many lanes as they declare. The grid returns to the top when [query] is not the one it last
 * showed, and otherwise stays where it was, also when the screen is left and shown again.
 * At the top it stays there when rows arrive above the first one; scrolled at all, the rows in view stay put.
 *
 * Down in the field goes to the first row below it that takes the focus, and Up from the first row to the field. A row
 * that gets the focus scrolls clear of the field, unless a press gave it: that leaves the grid where it is.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
@Suppress("LongParameterList", "LongMethod")
fun SearchScreen(
    listItems: ImmutableList<ListModel>,
    query: String,
    hint: String,
    clearContentDescription: String,
    backContentDescription: String,
    onQueryChange: (String) -> Unit,
    onClear: () -> Unit,
    onBack: () -> Unit,
    actionSink: ActionSink,
    showDebug: Boolean = false,
    modifier: Modifier = Modifier,
    itemContent: @Composable (
        model: ListModel,
        sink: ActionSink,
        debug: Boolean,
        modifier: Modifier,
        padding: PaddingValues,
    ) -> Unit = { model, sink, debug, mod, pad -> model.Content(sink, debug, mod, pad) },
) {
    Box(modifier = modifier.fillMaxSize()) {
        val belowSearchBar: Dp = BelowSearchBar
        val topInsets = WindowInsets.statusBars
        // Side cutouts and a landscape navigation bar, minus the edge a visible navigation rail already
        // clears. The same local the SAGE list screens read; this grid stands in for them.
        val sideInsets = LocalListSideInsets.current
        val consumedInsets = rememberConsumedWindowInsets()

        val contentPadding = WindowInsets(top = belowSearchBar)
            .add(topInsets)
            .add(WindowInsets(left = SCREEN_SIDE_MARGIN, right = SCREEN_SIDE_MARGIN))
            .add(sideInsets)
            .add(
                WindowInsets(
                    bottom = navigationBarBottomInset(consumedInsets.insets) +
                        LocalListBottomInset.current,
                ),
            )
            .asPaddingValues()

        val gridState = rememberLazyGridState()
        ScrollToTopOnNewQuery(query, gridState)
        // A new query's results may arrive after that scroll, some of them above the rows already there.
        val prependState = remember(gridState) { gridState.asPrependState() }
        KeepStartOnPrepend(prependState, keys = remember(listItems) { listItems.map { it.dataId } })

        val rowsFocus = remember { FocusRequester() }
        val fieldFocus = remember { FocusRequester() }
        val platformSpec = LocalBringIntoViewSpec.current
        val coveredTop = with(LocalDensity.current) { contentPadding.calculateTopPadding().toPx() }
        // The gap below the field is as tall as the one above it. A row that begins in it is in full view.
        val fieldBottom = coveredTop - with(LocalDensity.current) { FieldTopGap.toPx() }
        val belowSearchBarSpec = remember(platformSpec, coveredTop) { BelowSearchBarSpec(coveredTop, platformSpec) }
        CompositionLocalProvider(LocalBringIntoViewSpec provides belowSearchBarSpec) {
            LazyVerticalGrid(
                state = gridState,
                columns = GridCells.Adaptive(GridMinCellWidth),
                contentPadding = contentPadding,
                horizontalArrangement = Arrangement.spacedBy(GridSpacing),
                verticalArrangement = Arrangement.spacedBy(GridSpacing),
                modifier = Modifier
                    .fillMaxSize()
                    .leadUpTo(fieldFocus, rows = rowsFocus, top = fieldBottom)
                    .then(consumedInsets.modifier)
                    .watchPresses()
                    .testTag(SEARCH_GRID_TAG),
            ) {
                items(
                    items = listItems,
                    key = { it.dataId },
                    contentType = { it.layoutId() },
                    span = {
                        if (it.columns < 1) {
                            GridItemSpan(maxLineSpan)
                        } else {
                            GridItemSpan(it.columns)
                        }
                    },
                ) {
                    // A row that scrolls by itself, sideways, has nothing lying over it.
                    CompositionLocalProvider(LocalBringIntoViewSpec provides platformSpec) {
                        val rowModifier = animatedRowModifier(gridState, it.dataId)
                        itemContent(it, actionSink, showDebug, rowModifier, PaddingValues())
                    }
                }
            }
        }

        val topPaddingForSearchBar = topInsets.asPaddingValues().calculateTopPadding()

        SearchField(
            text = query,
            hint = hint,
            clearContentDescription = clearContentDescription,
            backContentDescription = backContentDescription,
            onValueChange = onQueryChange,
            onClear = onClear,
            onBack = onBack,
            focusRequester = fieldFocus,
            modifier = Modifier
                .leadDownTo(rowsFocus)
                .padding(top = topPaddingForSearchBar + FieldTopGap)
                .windowInsetsPadding(sideInsets),
        )

        // Scrim for the status bar, so the field reads cleanly under it.
        SearchScrim(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .height(topPaddingForSearchBar.times(2)),
        )
    }
}

/** Remembers the query with the screen's saved state, as [gridState] does its place, so the two come back together. */
@Composable
private fun ScrollToTopOnNewQuery(query: String, gridState: LazyGridState) {
    var shownQuery by rememberSaveable { mutableStateOf(query) }
    LaunchedEffect(query) {
        if (query != shownQuery) {
            // First, so that a scroll the user interrupts is not made again when they come back.
            shownQuery = query
            gridState.animateScrollToItem(0)
        }
    }
}

@Composable
internal fun SearchScrim(modifier: Modifier = Modifier) {
    val isDarkTheme = MaterialTheme.colorScheme.background.luminance() < DARK_LUMINANCE_THRESHOLD
    Spacer(
        modifier = modifier
            .testTag(SEARCH_SCRIM_TAG)
            .background(Brush.verticalGradient(colors = scrimColors(isDarkTheme))),
    )
}

// The app's own theme decides the scrim, not the system's: judge the scheme actually on screen.
private const val DARK_LUMINANCE_THRESHOLD = 0.5f

@Suppress("MagicNumber")
private fun scrimColors(isDarkTheme: Boolean) = if (isDarkTheme) {
    listOf(Color(0, 0, 0, 160), Color(0, 0, 0, 64), Color(0, 0, 0, 0))
} else {
    listOf(Color(255, 255, 255, 255), Color(255, 255, 255, 192), Color(255, 255, 255, 0))
}

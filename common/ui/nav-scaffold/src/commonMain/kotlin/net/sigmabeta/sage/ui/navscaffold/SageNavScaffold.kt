package net.sigmabeta.sage.ui.navscaffold

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import net.sigmabeta.sage.list.WidthClass
import net.sigmabeta.sage.ui.composables.TopBarScroll
import net.sigmabeta.sage.ui.composables.topBarNestedScroll
import net.sigmabeta.sage.ui.list.LocalListSideInsets

internal const val NAV_RAIL_TAG = "sage-nav-rail"
internal const val NAV_BAR_TAG = "sage-nav-bar"

/**
 * Shared app chrome: a rail or bottom bar, a top-bar slot, a snackbar host and the content area.
 *
 * The scaffold owns the window-inset decisions:
 * - The rail shows when [widthClass] is not [WidthClass.COMPACT] and [ShellChrome.showNavBar] is
 *   true, as a sibling beside the window's column. It pads `systemBars` union `displayCutout` on
 *   its start and vertical edges only, never the IME, so it does not resize for the keyboard.
 * - The column consumes the `safeDrawing` start inset beside a visible rail, so the top bar does
 *   not pad that edge again.
 * - The column gets `imePadding()`, so the top bar, content and bottom bar end directly above the
 *   keyboard; the consumed IME inset leaves their own navigation-bar bottom reads at zero.
 * - The bottom bar shows on [WidthClass.COMPACT] when [ShellChrome.showNavBar] is true, using
 *   Material's default insets. Items placed [ShellNavPlacement.RailOnly] are omitted and never
 *   selected there.
 * - Content receives the inner scaffold padding and the side insets in [LocalListSideInsets]. When
 *   the bottom bar is visible the content consumes the navigation-bar bottom inset, because the bar
 *   already covers it; list screens read their bottom navigation-bar inset net of consumed insets
 *   through the shared list-screens helper, so that consumption removes the duplicate padding.
 *   Without a bottom bar the content stays edge to edge and list screens pad that inset themselves.
 * - The snackbar host pads `safeDrawing` horizontally, plus the bottom edge when no bottom bar
 *   covers it.
 * - [TopBarCollapse] decides whether the top-bar nested-scroll connection is attached.
 *
 * [ShellChrome.showBottomOverlay] is carried here for a later bottom-overlay slice and is not read
 * by this scaffold yet. When [snackbarHostState] is null no snackbar host is drawn.
 */
@Composable
@Suppress("LongParameterList", "LongMethod")
fun SageNavScaffold(
    navItems: List<ShellNavItem>,
    selectedKey: String?,
    onSelect: (String) -> Unit,
    widthClass: WidthClass,
    chrome: ShellChrome,
    topBarScroll: TopBarScroll,
    topBar: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    topBarCollapse: TopBarCollapse = TopBarCollapse.Always,
    snackbarHostState: SnackbarHostState? = null,
    content: @Composable () -> Unit,
) {
    val layout = navLayoutFor(widthClass, chrome.showNavBar)
    val railVisible = layout == NavLayout.Rail
    val bottomBarVisible = layout == NavLayout.BottomBar

    val windowHeightDp = with(LocalDensity.current) {
        LocalWindowInfo.current.containerSize.height.toDp()
    }
    val scrollModifier = if (shouldAttachTopBarNestedScroll(topBarCollapse, windowHeightDp)) {
        Modifier.topBarNestedScroll(topBarScroll)
    } else {
        Modifier
    }
    val columnConsumeModifier = columnConsumedInsetSides(railVisible)?.let { sides ->
        Modifier.consumeWindowInsets(WindowInsets.safeDrawing.only(sides))
    } ?: Modifier

    Row(modifier = modifier.fillMaxSize()) {
        if (railVisible) {
            NavigationRail(
                modifier = Modifier.testTag(NAV_RAIL_TAG),
                windowInsets = WindowInsets.systemBars
                    .union(WindowInsets.displayCutout)
                    .only(railInsetSides),
            ) {
                navItemsFor(layout, navItems).forEach { item ->
                    NavigationRailItem(
                        selected = isNavItemSelected(item, selectedKey, layout),
                        onClick = { onSelect(item.key) },
                        icon = { NavIcon(item) },
                        label = { Text(item.label) },
                    )
                }
            }
        }

        Scaffold(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .then(columnConsumeModifier)
                .imePadding()
                .then(scrollModifier),
            topBar = {
                if (chrome.showTopBar) {
                    topBar()
                }
            },
            snackbarHost = {
                if (snackbarHostState != null) {
                    SnackbarHost(
                        hostState = snackbarHostState,
                        modifier = Modifier.windowInsetsPadding(
                            WindowInsets.safeDrawing.only(snackbarInsetSides(bottomBarVisible)),
                        ),
                    )
                }
            },
            bottomBar = {
                if (bottomBarVisible) {
                    NavigationBar(modifier = Modifier.testTag(NAV_BAR_TAG)) {
                        navItemsFor(layout, navItems).forEach { item ->
                            NavigationBarItem(
                                selected = isNavItemSelected(item, selectedKey, layout),
                                onClick = { onSelect(item.key) },
                                icon = { NavIcon(item) },
                                label = { Text(item.label) },
                            )
                        }
                    }
                }
            },
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
        ) { innerPadding ->
            CompositionLocalProvider(
                LocalListSideInsets provides WindowInsets.safeDrawing.only(listSideInsetSides(railVisible)),
            ) {
                val contentConsumeModifier = contentConsumedInsetSides(bottomBarVisible)?.let { sides ->
                    Modifier.consumeWindowInsets(WindowInsets.navigationBars.only(sides))
                } ?: Modifier
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .then(contentConsumeModifier),
                ) {
                    content()
                }
            }
        }
    }
}

@Composable
private fun NavIcon(item: ShellNavItem) {
    val badge = item.badge
    if (badge != null) {
        BadgedBox(badge = { badge() }) {
            item.icon()
        }
    } else {
        item.icon()
    }
}

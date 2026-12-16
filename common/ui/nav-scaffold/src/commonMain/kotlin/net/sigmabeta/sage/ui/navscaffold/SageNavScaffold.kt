package net.sigmabeta.sage.ui.navscaffold

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import net.sigmabeta.sage.list.WidthClass
import net.sigmabeta.sage.ui.composables.LocalAnimationScale
import net.sigmabeta.sage.ui.composables.TopBarScroll
import net.sigmabeta.sage.ui.composables.topBarNestedScroll
import net.sigmabeta.sage.ui.list.LocalListBottomInset
import net.sigmabeta.sage.ui.list.LocalListSideInsets

/** Test tag on the navigation rail this scaffold draws on non-compact windows. */
const val NAV_RAIL_TAG = "sage-nav-rail"

/** Test tag on the bottom navigation bar this scaffold draws on compact windows. */
const val NAV_BAR_TAG = "sage-nav-bar"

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
 * - The bottom overlay runs inside the content area, aligned bottom-centre over the content and
 *   padded `safeDrawing` horizontally plus the bottom edge. Because that padding is
 *   consumption-aware it adds nothing under a visible bottom bar or an open keyboard, and clears
 *   the system navigation bar when neither is there. It is shown while
 *   [ShellChrome.showBottomOverlay] is true and slides in and out vertically. The scaffold measures
 *   the overlay content itself and provides its animated height in [LocalListBottomInset] while it
 *   is shown; an overlay that draws nothing reserves zero.
 * - The snackbar host pads `safeDrawing` horizontally, plus the bottom edge when no bottom bar
 *   covers it, and sits above the reserved bottom-overlay height.
 * - [ShellChrome.showTopBar] is the only gate on the [topBar] slot: the scaffold shows and hides it
 *   with an expand/shrink and fade, whatever the slot draws. Callers leave the slot's own
 *   visibility alone (for `SageTopBar`, keep the default `visible = true`), so the bar is not
 *   gated twice and the animation plays. The slot stays composed while it animates out, so its
 *   content keeps running (effects, measurement) until the exit finishes.
 * - [TopBarCollapse] decides whether the top-bar nested-scroll connection is attached; when it
 *   detaches as the window grows, a collapsed bar animates back open.
 *
 * When [snackbarHostState] is null no snackbar host is drawn.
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
    bottomOverlay: (@Composable () -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val layout = navLayoutFor(widthClass, chrome.showNavBar)
    val railVisible = layout == NavLayout.Rail
    val bottomBarVisible = layout == NavLayout.BottomBar

    val windowHeightDp = with(LocalDensity.current) {
        LocalWindowInfo.current.containerSize.height.toDp()
    }
    val attachTopBarNestedScroll = shouldAttachTopBarNestedScroll(topBarCollapse, windowHeightDp)
    val scrollModifier = if (attachTopBarNestedScroll) {
        Modifier.topBarNestedScroll(topBarScroll)
    } else {
        Modifier
    }
    val animationScale = LocalAnimationScale.current
    // When the window grows out of TopBarCollapse.ShortWindowsOnly the nested-scroll connection is
    // detached, so nothing else would bring a collapsed bar back after an in-place config change.
    LaunchedEffect(attachTopBarNestedScroll) {
        if (!attachTopBarNestedScroll) {
            topBarScroll.animateToExpanded(animationScale)
        }
    }
    val columnConsumeModifier = columnConsumedInsetSides(railVisible)?.let { sides ->
        Modifier.consumeWindowInsets(WindowInsets.safeDrawing.only(sides))
    } ?: Modifier
    var overlayHeight by remember { mutableStateOf<Dp?>(null) }
    val reservedOverlayHeight by animateDpAsState(
        targetValue = reservedBottomOverlayHeight(
            measuredHeight = overlayHeight,
            showOverlay = chrome.showBottomOverlay,
            hasOverlay = bottomOverlay != null,
        ),
        label = "SageNavScaffold.listBottomInset",
    )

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
                // The single visibility gate for the top bar; the slot itself stays visible.
                AnimatedVisibility(
                    visible = chrome.showTopBar,
                    enter = expandVertically() + fadeIn(),
                    exit = shrinkVertically() + fadeOut(),
                ) {
                    topBar()
                }
            },
            snackbarHost = {
                if (snackbarHostState != null) {
                    SnackbarHost(
                        hostState = snackbarHostState,
                        modifier = Modifier
                            .windowInsetsPadding(
                                WindowInsets.safeDrawing.only(snackbarInsetSides(bottomBarVisible)),
                            )
                            .padding(bottom = reservedOverlayHeight),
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
                LocalListBottomInset provides reservedOverlayHeight,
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
                    val overlay = bottomOverlay
                    if (overlay != null) {
                        BottomOverlaySlot(
                            visible = chrome.showBottomOverlay,
                            onHeightChanged = { overlayHeight = it },
                            modifier = Modifier.align(Alignment.BottomCenter),
                        ) {
                            overlay()
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BottomOverlaySlot(
    visible: Boolean,
    onHeightChanged: (Dp) -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val density = LocalDensity.current
    AnimatedVisibility(
        visible = visible,
        enter = slideInVertically(initialOffsetY = { it }),
        exit = slideOutVertically(targetOffsetY = { it }),
        modifier = modifier.windowInsetsPadding(
            WindowInsets.safeDrawing.only(bottomOverlayInsetSides),
        ),
    ) {
        Box(
            modifier = Modifier.onSizeChanged { size ->
                onHeightChanged(with(density) { size.height.toDp() })
            },
        ) {
            content()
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

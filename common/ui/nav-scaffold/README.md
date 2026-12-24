# `:common:ui:nav-scaffold`

> The shared app chrome: a navigation rail or bottom bar, a top-bar slot, a snackbar host and the
> content area, with every window-inset decision in one place.

An unsuffixed shared UI module. It is navigation-library-free and holds no app state: the caller
supplies the destinations, the selected key, the width class, the chrome flags, the top-bar slot and
the content. Use it for an app shell, previews, screenshot fixtures and login surfaces, or build a
navigation-library shell on top of it.

## Contents

- **`SageNavScaffold`**: draws the rail (when the width class is not `COMPACT` and the nav bar is
  shown) as a sibling beside the column, the inner `Scaffold` with the top bar, snackbar host,
  bottom bar (on `COMPACT` when the nav bar is shown), optional bottom overlay and content, and
  provides `LocalListSideInsets` and `LocalListBottomInset` to the content.
- **`ShellNavItem` / `ShellNavPlacement`**: one destination's key, label, icon, optional badge and
  placement. `Both` shows in the rail and bottom bar; `RailOnly` shows only in the rail.
- **`ShellChrome`**: visibility of the top bar, navigation bar and bottom overlay.
- **`TopBarCollapse`**: `Always` attaches `Modifier.topBarNestedScroll(topBarScroll)` on every
  window; `ShortWindowsOnly(maxHeight = 480.dp)` attaches it only when the window is shorter than
  `maxHeight`. When the window grows past `maxHeight` and the connection detaches, a collapsed bar
  animates back open.
- **`SCREEN_SIDE_MARGIN`**: the 16 dp between a screen's content and the sides of the content area.
  Pass it as the list screens' `sideMargin`; `SageSettingsContent` and `SearchScreen` use it too, so an
  app does not declare it per screen.
- **`NAV_RAIL_TAG` / `NAV_BAR_TAG`**: public test tags on the rail and the bottom bar, for app and
  shell UI tests.

```kotlin
val scroll = rememberTopBarScroll()

SageNavScaffold(
    navItems = listOf(
        ShellNavItem("home", "Home", icon = { Icon(HomeIcon, contentDescription = null) }),
        ShellNavItem("profile", "Profile", icon = { Icon(ProfileIcon, contentDescription = null) },
            placement = ShellNavPlacement.RailOnly),
    ),
    selectedKey = activeTabKey,
    onSelect = { key -> selectTab(key) },
    widthClass = currentWindowWidthClass(),
    chrome = chrome,
    topBarScroll = scroll,
    topBar = {
        SageTopBar(
            title = title,
            scroll = scroll,
            leading = TopBarLeading.Menu(description = menuText, onClick = onMenu),
        )
    },
    snackbarHostState = snackbarHostState,
) {
    ActiveScreen()
}
```

`SageNavScaffold` applies the inner `Scaffold`'s padding to the content and wraps it with the side
and bottom-inset locals. `ShellChrome.showTopBar` is the only gate on the `topBar` slot: the
scaffold expands/shrinks and fades whatever the slot draws, so the slot should not hide itself too
(leave `SageTopBar`'s `visible` at its default). The slot stays composed during its exit animation
and leaves composition once the bar has shrunk away. When `snackbarHostState` is null no snackbar host is drawn.

## Bottom overlay

The optional `bottomOverlay` slot (for example a mini-player) draws inside the content area, aligned
bottom-centre over the content. It slides in and out vertically while `ShellChrome.showBottomOverlay`
is true. Its `safeDrawing` horizontal and bottom padding is consumption-aware: under a visible bottom
bar or an open keyboard it adds nothing, and with no bottom bar it clears the system navigation bar
without applying a rail's consumed start inset twice.

The scaffold measures the overlay content itself — not its inset padding — and provides that
animated height through `LocalListBottomInset` while the overlay exists and is shown; otherwise it
provides `0.dp`. The reserved height never includes the system navigation bar or the keyboard. An
overlay that composes to nothing measures zero, so no visibility callback is needed. The snackbar
host is padded by the same reserved height so it floats above the overlay.

## Inset policy

| Part | Insets it applies | Consumed insets it leaves below |
| --- | --- | --- |
| Rail | `systemBars` ∪ `displayCutout`, `Start + Vertical` only; never the IME | — |
| Column beside the rail | — | `safeDrawing.only(Start)`, so the top bar does not pad the start edge again |
| Whole column (top bar, content, bottom bar) | `imePadding()` | The IME inset, so the bottom bar and lists read zero through the consumed-insets helper while the keyboard is open and the chrome ends directly above it |
| Bottom bar | Material `NavigationBar` defaults | — |
| Content | Inner scaffold padding | `navigationBars.only(Bottom)` only while the bottom bar is visible; list screens and `SearchScreen` read their bottom navigation-bar inset through `:common:ui:list-screens`' consumed-insets helper, so this consumption removes the duplicate navigation-bar padding. With no bottom bar nothing is consumed and lists draw edge to edge and pad the navigation bar themselves. The pure decision is pinned by `content consumes the bottom navigation bar only while the bottom bar shows` |
| `LocalListSideInsets` | — | `safeDrawing.only(End)` beside a visible rail, else `safeDrawing.only(Horizontal)` |
| Bottom overlay | `safeDrawing.only(Horizontal + Bottom)`, consumption-aware so it adds nothing under a bottom bar or the IME and clears the system navigation bar without a bottom bar | — |
| `LocalListBottomInset` | — | The overlay's own measured height while shown (`0.dp` otherwise); never the navigation bar or keyboard |
| Snackbar host | `safeDrawing.only(Horizontal)`, plus `Bottom` when there is no bottom bar, plus the reserved bottom-overlay height | — |

The rail is a sibling of the column, so it spans the window height and never resizes for the IME.
The keyboard behaviour (the column ending above the keyboard, the rail staying put, and navigation
bar bottom reads going to zero) depends on real platform insets: the desktop JVM host reports zero
insets for all of them, so the JVM tests pin the pure decisions and the rendered layout, while
device checks cover the IME behaviour.

Items placed `RailOnly` are omitted from the bottom bar, and selecting one leaves every bottom bar
item unselected. The pure decisions (`navLayoutFor`, `navItemsFor`, `isNavItemSelected`,
`railInsetSides`, `bottomOverlayInsetSides`, `reservedBottomOverlayHeight`, the inset-side helpers
and `shouldAttachTopBarNestedScroll`) are unit-tested in `NavScaffoldPolicyTest`;
`SageNavScaffoldTest` drives the real composable with `runComposeUiTest` on the JVM.

## Module facts

- **Plugin:** `sage.kmp` + `sage.kmp.js` + `sage.compose.kmp` + `sage.compose.uitest`
- **Targets:** Android, JVM, JS
- **SAGE/module dependencies:** `:common:list`, `:common:ui:composables`, `:common:ui:list-screens`
  (`api`)
- **Tests:** `NavScaffoldPolicyTest` (pure decisions), `SageNavScaffoldTest` (Compose UI on the JVM)

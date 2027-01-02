# `:common:ui:nav-scaffold`

> The shared app chrome: a navigation rail or bottom bar, a top-bar slot, a snackbar host and the
> content area, with every window-inset decision in one place.

An unsuffixed shared UI module. It is navigation-library-free and holds no app state: the caller
supplies the destinations, the selected key, the width class, the chrome flags, the top-bar slot and
the content. Use it for an app shell, previews, screenshot fixtures and login surfaces, or build a
navigation-library shell on top of it.

## Contents

- **`SageNavScaffold`**: draws the rail (when the width class is not `COMPACT` and the nav bar is
  shown), the inner `Scaffold` with the top bar, snackbar host, bottom bar (on `COMPACT` when the nav
  bar is shown), optional bottom overlay and content, and provides `LocalListSideInsets` and
  `LocalListBottomInset` to the content.
- **`ShellScreenArea`**: lays out one screen beside and between the bars of its own `ShellChrome`. The
  scaffold does it for its whole content; a shell with several screens does it for each of them.
- **`Modifier.clearOfSystemBars()`**: keeps something clear of the system's bars too, as they come and go. See
  [Content that no bar may cover](#content-that-no-bar-may-cover).
- **`ShellNavItem` / `ShellNavPlacement`**: one destination's key, label, icon, optional badge and
  placement. `Both` shows in the rail and bottom bar; `RailOnly` shows only in the rail. A label that
  is drawn must be one word of at most 10 characters or the scaffold throws; a screen's own title may
  be longer. With five items on a 360 dp wide phone, some 9-letter labels already wrap, so keep them
  shorter there.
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

`ShellChrome` holds the only gates on the bars, so the `topBar` slot should not hide itself too (leave
`SageTopBar`'s `visible` at its default). A bar stays composed until it is out of the window. When
`snackbarHostState` is null no snackbar host is drawn.

## Bars that come and go

- The rail, the bottom bar and the top bar slide out of the window and back in, together, each past its own
  edge. They take as long as Android's system bars do, and so move with them when both are hidden. With
  animations off (`LocalAnimationScale` at 0) they take one step.
- The bars pad the system's bars whether those are shown or hidden (`steadyBarInsets()` in
  `:common:ui:composables`), so they don't change size while the system's go.
- Content ends at the bars, and its edges follow them as they slide.
- A press on a bar never reaches the content, also where that is under the bar.

### One screen after another

While one screen replaces another, both are on screen and their chrome may differ. With
`contentKeepsClear = false` the content gets the whole window, and calls `ShellScreenArea(chrome)` around each
screen with that screen's own chrome. Each then stays at the place and the size its own bars leave it, while the
bars come and go over the two. A screen that takes another's place with no transition, sharing a pane with it,
passes `startsAtBars = true`: it starts at the bars as they are and goes along with them.

A screen on its way out passes `isLeaving = true`. An app often shows its bars again as soon as the route changes,
while the screen that hid them is still sliding out: that screen then keeps its place and its size, whatever becomes
of its own chrome and of the system's bars. `SageTabShell` does all this for its screens, so an app on it does
nothing.

### Content that no bar may cover

A screen ends at the shell's bars, but the system's can still be over it: the navigation bar below a screen with
only a rail, or any of them once the shell's are gone. A list draws under those and pads its ends. A viewer's page
must not be covered at all:

```kotlin
Box(Modifier.fillMaxSize().background(Color.Black).clearOfSystemBars()) { // a screen, between the shell's bars
    PageStrip(…, Modifier.fillMaxSize())                                 // what all the bars leave free
}
```

- In every frame it is what the shell's and the system's bars leave free: it shrinks as they slide in and grows as
  they slide out. With no bars it has the whole window.
- Put it on something that fills its screen, with no padding in between.
- It consumes what it pads, so what is inside reads only the rest of `safeDrawing`, such as a cutout.
- Outside a `SageNavScaffold` it pads the system's bars.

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
| Rail | `steadyBarInsets()`, `Start + Vertical` only; never the IME | — |
| Top bar | Its own (`SageTopBar`: `steadyBarInsets()`) | It is laid out beside the rail, whose start inset is consumed for it |
| Everything but the rail | `imePadding()` | The IME inset, so the bottom bar and lists read zero through the consumed-insets helper while the keyboard is open and the chrome ends directly above it |
| Bottom bar | `steadyBarInsets()`, `Horizontal + Bottom` | — |
| Content (`ShellScreenArea`) | What the bars of its chrome take from each side | `safeDrawing` at the start and the bottom, as far as the rail and the bottom bar cover it; list screens and `SearchScreen` read their bottom navigation-bar inset through `:common:ui:list-screens`' consumed-insets helper, so nothing is padded twice. With no bottom bar nothing is consumed there, and lists draw edge to edge and pad the navigation bar themselves. The top is never consumed |
| `Modifier.clearOfSystemBars()` | What `systemBars` has beyond the bars of the screen's chrome, as it slides | `systemBars` and the shell's bars |
| `LocalListSideInsets` | — | `steadyBarInsets()` at the sides, less what the rail covers |
| Bottom overlay | `safeDrawing.only(Horizontal + Bottom)`, consumption-aware so it adds nothing under a bottom bar or the IME and clears the system navigation bar without a bottom bar | — |
| `LocalListBottomInset` | — | The overlay's own measured height while shown (`0.dp` otherwise); never the navigation bar or keyboard |
| Snackbar host | The bars, what `safeDrawing` has beyond them at the sides and the bottom, and the reserved bottom-overlay height | — |

The rail spans the window height and never resizes for the IME.
The keyboard behaviour (the rest ending above the keyboard, the rail staying put, and navigation
bar bottom reads going to zero) depends on real platform insets: the desktop JVM host reports zero
insets for all of them, so the JVM tests pin the pure decisions and the rendered layout, while
device checks cover the IME behaviour.

Items placed `RailOnly` are omitted from the bottom bar, and selecting one leaves every bottom bar
item unselected. The pure decisions (`navLayoutFor`, `navItemsFor`, `isNavItemSelected`,
`railInsetSides`, `bottomBarInsetSides`, `bottomOverlayInsetSides`, `reservedBottomOverlayHeight` and `shouldAttachTopBarNestedScroll`) are unit-tested in `NavScaffoldPolicyTest`;
`SageNavScaffoldTest` drives the real composable with `runComposeUiTest` on the JVM, and
`ShellAreaTest` watches the bars frame by frame as they come and go. `ShellInsetsTest` covers the table above
over made-up system bars: the snackbar, list, start and navigation-bar insets, with and without the bars, a page
that no bar covers in any frame, and a screen that is leaving.

## Module facts

- **Plugin:** `sage.kmp` + `sage.kmp.js` + `sage.compose.kmp` + `sage.compose.uitest`
- **Targets:** Android, JVM, JS
- **SAGE/module dependencies:** `:common:list`, `:common:ui:composables`, `:common:ui:list-screens`
  (`api`)
- **Tests:** `NavScaffoldPolicyTest` (pure decisions), `SageNavScaffoldTest`,
  `ShellAreaTest` and `ShellInsetsTest` (Compose UI on the JVM)

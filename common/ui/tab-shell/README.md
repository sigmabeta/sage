# `:common:ui:tab-shell`

> The Voyager tab shell: a `TabNavigator` of `ShellTab`s rendered inside `SageNavScaffold`, with one
> Voyager back stack per tab, SAGE's tab-switch animation, Voyager's `SlideTransition` for push/pop,
> the tab re-entry rule, tabless screens and route reporting.

This is the second of SAGE's two navigation modules: `:common:ui:nav-scaffold` owns layout, insets
and chrome; `:common:ui:tab-shell` adds the Voyager-aware tab model and stacks on top of it. Apps
supply their tabs, roots and screens; the shell owns the navigation state.

## Declaring tabs

Extend `ShellTab` with a stable `key`, a `ShellNavItem` and a long-lived `root` screen:

```kotlin
data object HomeTab : ShellTab(
    key = "home",
    navItem = ShellNavItem("home", "Home", icon = { Icon(HomeIcon, contentDescription = null) }),
    root = HomeRoot,
)

data object SearchTab : ShellTab(
    key = "search",
    navItem = ShellNavItem("search", "Search", icon = { Icon(SearchIcon, contentDescription = null) }),
    root = SearchRoot,
)

data object ProfileTab : ShellTab(
    key = "profile",
    navItem = ShellNavItem(
        "profile",
        "Profile",
        icon = { Icon(ProfileIcon, contentDescription = null) },
        placement = ShellNavPlacement.RailOnly,
    ),
    root = ProfileRoot,
)

@Composable
fun AppShell(widthClass: WidthClass) {
    SageTabShell(
        tabs = listOf(HomeTab, SearchTab, ProfileTab),
        widthClass = widthClass,
        topBar = ShellTopBarOptions(
            menuDescription = strings.openMenu,
            backDescription = strings.back,
            onMenu = { shellNavigator.navigateTo(ShellTarget("settings")) },
        ),
        snackbarHostState = snackbarHostState,
    )
}
```

`root` should be a long-lived object (a `data object` or app singleton): its screen key is stable,
so Voyager keeps that screen's view model and saveable state while its tab is off screen. The tab's
`key` is both Voyager's `ScreenKey` for the tab and the key the nav chrome selects.

## Chrome and title

The shell owns chrome and the title, and draws the top bar itself. A screen hides part of the
chrome or reports its title with the request composables:

```kotlin
@Composable
fun PlayerScreen() {
    RequestShellChrome(ShellChrome(showTopBar = false, showBottomOverlay = false))
    ReportShellTitle(TitleBarModel(title = nowPlayingTitle, subtitle = artist, shouldShowBack = true))
    // ...
}
```

- `RequestShellChrome(chrome)` registers a `ShellChrome` request for the screen that calls it while
  that screen is composed; `ReportShellTitle(model)` does the same for a `TitleBarModel`.
- Requests are keyed by the screen making them. `SageTabShell` provides an internal per-screen key
  to each screen inside its tab's `SlideTransition`, and `RequestShellChrome`/`ReportShellTitle`
  register in a `DisposableEffect` and remove the entry on dispose.
- The effective chrome and title are those of the shell's active top screen (`activeScreen`), else
  `defaultChrome` for chrome and no report (so the title falls back to the tab label) for the
  title. That gives reset-to-defaults on every route change without the ordering race between a
  shell reset effect and the new screen's request, and stops the outgoing screen's request from
  applying the moment the route changes.
- `LocalShellChrome` exposes the `ShellChromeController` itself for code that needs the controller
  in an effect; screens should use the two request composables.

## The top bar

`ShellTopBarOptions` configures the `SageTopBar` the shell draws; the shell supplies the rest:

- `menuDescription` and `backDescription` are the app's localized accessibility descriptions.
- `onMenu` is the menu action. With `onMenu == null` a root shows no leading affordance
  (`TopBarLeading.None`).
- `centered`, `colors` and `actions` pass through to `SageTopBar`.
- `titleContent`, when set, replaces the text title and receives the top screen's reported
  `TitleBarModel?` (for example to draw a subtitle).

The title text is the reported `title` or, without one, the current tab's `navItem.label`. The
leading affordance is Back when the reported `TitleBarModel.shouldShowBack` is true, or when there
is no report and the active tab can pop (a tabless screen is always pushed, so it gets Back);
otherwise it is Menu when `onMenu` is set, else nothing. The bar's visibility is the effective
chrome's `showTopBar`; the shell scrolls it with its own `TopBarScroll` and re-expands it on route
changes.

## Navigation

`LocalShellNavigator` is provided to the top bar and every screen:

- `push(screen)` pushes onto the active tab unless the same screen key is already on top.
- `pop()` pops the active tab only and returns false at its root.
- `back()` runs the shell's Back policy below, so screens and view models can run `NavigateBack`
  through the same entry point as the top-bar arrow and platform Back.
- `selectTab(key)` selects a tab; `navigateTo(ShellTarget(tabKey, screen))` switches tab if needed,
  then once that tab's navigator registers pops it to its root and pushes `screen`.
- `route` is the visible `ShellRoute(tabKey, top)`; `top` is null at a tab root.
- `canPop` reports whether the active tab's stack can pop.

Screen push/pop plays Voyager's `SlideTransition`; tab changes play SAGE's `tabSwitchTransition`
with `tabSwitchSpec(LocalAnimationScale.current)`. Each screen is wrapped in
`WithPerScreenViewModelStore`.

### The re-entry rule

A tab switch never pops the outgoing tab: it stays intact while the exit animation plays and is
marked to reopen at its root the next time it is composed, so the pop is never visible and popped
screens release their view models the normal way. Re-tapping the selected tab pops it to its root in
place, because that tap's whole point is the reset. The pending reset set is saved with
`rememberSaveable`, so a process restore or recreation keeps the same policy.

### Tabless screens

A screen that implements `TablessScreen` and `Screen` (for example now playing or settings) can be
pushed onto the active tab and belongs to no tab. While it is on top, `SageTabShell` passes a null
selected key to `SageNavScaffold`, so no nav item is selected.

### Back policy

Every Back input — the top-bar Back arrow, platform Back, Voyager's `onBackPressed` for a pushed
screen and `ShellNavigator.back()` — runs one policy (`shellBackActionFor`):

| Active state | Action | Effect |
|---|---|---|
| active tab can pop | `Pop` | pop the active tab's stack |
| at a non-home tab root | `SelectHome` | select the home tab |
| at the home tab root | `Outer` | call `onOuterBack` |

`SelectHome` goes through the normal tab switch, so the tab being left is marked to reopen at its
root on the next entry. `onOuterBack` is the host's default Back behaviour above the shell (on
Android the activity finishes; desktop has nothing above).

### Platform Back wiring

`LocalShellPlatformBack` is the platform's whole-window Back input (`ShellPlatformBack`). The
shell calls `Handler(enabled = !canPop, onBack = back)` and wraps its root with `wrap(modifier,
back)`. `enabled` is false while the active tab can pop because Voyager's inner `Navigator` pops a
pushed screen itself; at a tab root the handler owns the request and runs the policy.

- **Android:** default `BackHandler` from `activity-compose`, enabled only at a tab root.
- **JVM and JS:** the default is a no-op.
- **Desktop:** the app provides `DesktopShellPlatformBack(backKeys)` through
  `LocalShellPlatformBack`:

  ```kotlin
  val backKeys: Flow<Unit> = ... // Escape/Backspace signals from the window key handler
  CompositionLocalProvider(
      LocalShellPlatformBack provides DesktopShellPlatformBack(backKeys),
  ) {
      SageTabShell(...)
  }
  ```

  Its `Handler` collects `backKeys` and ignores `enabled` (nothing else on desktop pops a pushed
  screen, so the policy decides at every level); its `wrap` adds
  `Modifier.backMouseButton` from `:common:ui:desktop-window` so the mouse back button runs the same
  policy.

### Route reporting

`onRouteChanged(ShellRoute)` fires once for the initial route and once for each visible route
change, keyed by the tab and top screen keys (with a fallback to the current tab's root while a
tab's navigator registration lags one frame behind a switch). The shell also owns the
`TopBarScroll` and calls `ReExpandTopBarOnRouteChange` on the same key.

## Seams for later work

- **Browser history:** `ShellTarget`/`ShellRoute` are the route types a URL codec and history bridge
  translate; `navigateTo` already applies an external route through the pending-target mechanism.
  `ShellNavigator.back()` has a single hook before the policy for browser history to own Back
  first.

## Tests

`jvmTest` covers the pure decisions (`selectedNavKey`, `tabTapFor`, `activeScreenFor`,
`shellRouteFor`/`shellRouteKey`, effective chrome and title, top-bar title and leading,
`shellBackActionFor`, the active-tab navigator's saver) in `TabShellPolicyTest`, and drives the real
shell with `runComposeUiTest` in `SageTabShellTest` (including the Back policy through the top bar,
platform Back, `ShellNavigator.back()` and a desktop `backKeys` flow).
`StateRestorationTester` is not implemented on the JVM host, so the reset-on-entry saver is tested
directly rather than through a recreated composition.

## Module facts

- **Plugin:** `sage.kmp` + `sage.kmp.js` + `sage.compose.kmp` + `sage.compose.uitest`
- **Targets:** Android, JVM, JS
- **SAGE/module dependencies:** `:common:ui:nav-scaffold`, `:common:ui:composables`,
  `:common:ui:components` (`api`); `:common:ui:voyager` (`implementation`); Voyager `navigator` and
  `tab-navigator` (`api`), `transitions` (`implementation`); `jvmMain`: `:common:ui:desktop-window`
  (`implementation`) and coroutines (`api`); `androidMain`: `androidx-activity-compose`
  (`implementation`)
- **Tests:** `TabShellPolicyTest` (pure decisions), `SageTabShellTest` (Compose UI on the JVM)

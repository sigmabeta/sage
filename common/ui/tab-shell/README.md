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
        topBar = {
            val scroll = LocalShellTopBarScroll.current
            SageTopBar(title = title, scroll = scroll, leading = leading)
        },
        snackbarHostState = snackbarHostState,
    )
}
```

`root` should be a long-lived object (a `data object` or app singleton): its screen key is stable,
so Voyager keeps that screen's view model and saveable state while its tab is off screen. The tab's
`key` is both Voyager's `ScreenKey` for the tab and the key the nav chrome selects.

## Navigation

`LocalShellNavigator` is provided to the top bar and every screen:

- `push(screen)` pushes onto the active tab unless the same screen key is already on top.
- `pop()` pops the active tab only and returns false at its root.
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

### Back and route reporting

Back handling is one internal `handleShellBack` function: for now it pops the active tab, otherwise
calls `onOuterBack`. `onRouteChanged(ShellRoute)` fires once for the initial route and once for each
visible route change, keyed by the tab and top screen keys (with a fallback to the current tab's
root while a tab's navigator registration lags one frame behind a switch). The shell also owns the
`TopBarScroll` and calls `ReExpandTopBarOnRouteChange` on the same key. The scroll is exposed to
`topBar` through `LocalShellTopBarScroll`; read it inside that slot.

## Seams for later work

- **Shell-owned chrome and title**: `chrome` is passed through to `SageNavScaffold` for now; a
  controller and reset-on-route-change will slot in between `SageTabShell` and the scaffold.
- **Back policy**: `handleShellBack` is the single place the platform Back, top-bar arrow and screen
  Back requests meet; a wider policy replaces its body.
- **Browser history**: `ShellTarget`/`ShellRoute` are the route types a URL codec and history bridge
  translate; `navigateTo` already applies an external route through the pending-target mechanism.

## Tests

`jvmTest` covers the pure decisions (`selectedNavKey`, `tabTapFor`, `activeScreenFor`,
`shellRouteFor`/`shellRouteKey`, the active-tab navigator's saver and `handleShellBack`) in
`TabShellPolicyTest`, and drives the real shell with `runComposeUiTest` in `SageTabShellTest`.
`StateRestorationTester` is not implemented on the JVM host, so the reset-on-entry saver is tested
directly rather than through a recreated composition.

## Module facts

- **Plugin:** `sage.kmp` + `sage.kmp.js` + `sage.compose.kmp` + `sage.compose.uitest`
- **Targets:** Android, JVM, JS
- **SAGE/module dependencies:** `:common:ui:nav-scaffold`, `:common:ui:composables`
  (`api`); `:common:ui:voyager` (`implementation`); Voyager `navigator` and `tab-navigator` (`api`),
  `transitions` (`implementation`)
- **Tests:** `TabShellPolicyTest` (pure decisions), `SageTabShellTest` (Compose UI on the JVM)

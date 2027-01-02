# `:common:ui:tab-shell`

> The Voyager tab shell: a `TabNavigator` of `ShellTab`s rendered inside `SageNavScaffold`, with one
> Voyager back stack per tab, SAGE's tab-switch animation, a horizontal slide for push/pop,
> the tab re-entry rule, tabless screens and route reporting.

This is the second of SAGE's two navigation modules: `:common:ui:nav-scaffold` owns layout, insets
and chrome; `:common:ui:tab-shell` adds the Voyager-aware tab model and stacks on top of it. Apps
supply their tabs, roots and screens; the shell owns the navigation state.

## Declaring tabs

Extend `ShellTab` with a `ShellNavItem` and a long-lived `root` screen. The nav item's `key` is the
tab's key:

```kotlin
data object HomeTab : ShellTab(
    navItem = ShellNavItem("home", "Home", icon = { Icon(HomeIcon, contentDescription = null) }),
    root = HomeRoot,
)

data object SearchTab : ShellTab(
    navItem = ShellNavItem("search", "Search", icon = { Icon(SearchIcon, contentDescription = null) }),
    root = SearchRoot,
)

data object ProfileTab : ShellTab(
    navItem = ShellNavItem(
        "profile",
        "Profile",
        icon = { Icon(ProfileIcon, contentDescription = null) },
        placement = ShellNavPlacement.RailOnly,
    ),
    root = ProfileRoot,
)

@Composable
fun AppShell(
    widthClass: WidthClass,
    menuDescription: String, // localized, from the app's string table
    backDescription: String,
    snackbarHostState: SnackbarHostState,
) {
    // ShellTopBarOptions and ShellNavItem hold lambdas: build them once with remember (or as
    // singletons, like the tabs above), not inline on every recomposition.
    val tabs = remember { listOf(HomeTab, SearchTab, ProfileTab) }
    val topBar = remember(menuDescription, backDescription) {
        ShellTopBarOptions(
            menuDescription = menuDescription,
            backDescription = backDescription,
            onMenu = { navigator -> navigator.push(SettingsScreen) },
        )
    }
    SageTabShell(
        tabs = tabs,
        widthClass = widthClass,
        topBar = topBar,
        snackbarHostState = snackbarHostState,
    )
}
```

`root` should be a long-lived object (a `data object` or app singleton): its screen key is stable,
so Voyager keeps that screen's view model and saveable state while its tab is off screen. The tab's
key (its `navItem.key`) is Voyager's `ScreenKey` for the tab, the key the nav chrome selects and
`ShellTarget.tabKey`, so it must be stable and unique among the tabs.

The `tabs` list may change while the shell is shown, for example when the language changes. The shell
matches the selected tab by key, so the title and nav item take the new list's label without a tab
switch. The selected tab's stack stays as it is, including screens with no URL on the web, and a
navigation still waiting for its tab goes ahead. Keep a tab's `root` key the same: a new root does not replace the one
already on the stack. When the new list no longer has the selected tab, the shell selects the home tab
and, on the web, rewrites the current history entry; if the tab comes back later it reopens at its root.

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

Chrome and title known up front belong on the screen itself, through `ShellChromeScreen`:

```kotlin
object SettingsScreen : Screen, ShellChromeScreen {
    override val shellChrome = ShellChrome(showBottomOverlay = false)
    override val shellTitle = TitleBarModel(title = "Settings")
    // ...
}
```

- The shell reads `ShellChromeScreen.shellChrome` and `shellTitle` from the active top screen while
  it composes, so they apply from the screen's first frame. `null` keeps `defaultChrome` or the tab
  label. A non-null `shellChrome` replaces `defaultChrome` whole; it is not merged with it, so
  start from the app's default (`defaultChrome.copy(showNavBar = false)`) to change one flag.
- A reported `TitleBarModel.shouldShowBack` defaults to `true`, and the shell shows Back whenever
  the report says so, even at a tab root. A screen that reports a title at a tab root (through
  `ReportShellTitle`, or `ShellChromeScreen.shellTitle`) must pass `shouldShowBack = false`, or the
  bar shows Back instead of Menu.
- `RequestShellChrome(chrome)` registers a `ShellChrome` request for the screen that calls it while
  that screen is composed; `ReportShellTitle(model)` does the same for a `TitleBarModel`. They
  register in a `DisposableEffect`, so they apply from the frame after the screen first composes:
  use them for chrome or titles that change while the screen is shown. A request wins over the
  screen's `ShellChromeScreen` declaration.
- Requests are keyed by the tab and screen making them (an internal tab-and-screen key): `SageTabShell`
  provides an internal per-screen key to each screen inside its tab's screen transition, and the
  request removes its entry on dispose. The same screen key in two tabs therefore files two
  separate requests.
- The effective chrome and title are those of the shell's active top screen, else
  `defaultChrome` for chrome and no title (so the title falls back to the tab label). That gives
  reset-to-defaults on every route change without the ordering race between a shell reset effect
  and the new screen's request, and stops the outgoing screen's request from applying the moment
  the route changes.
- The bars slide in and out as the effective chrome changes. Each screen is laid out beside the bars of its
  own chrome (`ShellScreenArea`), so a screen sliding in or out keeps its size meanwhile. On a shared-pane
  swap nothing slides, so the arriving screen starts at the bars as they are and goes along with them: the
  list pane doesn't jump when the two screens' chrome differs. A screen that is leaving, or is in another tab than
  the one shown, keeps its place whatever the bars do next, also when it changes its own chrome.
- The chrome controller behind the requests is internal; screens use `ShellChromeScreen` and the two
  request composables.

## The top bar

`ShellTopBarOptions` configures the `SageTopBar` the shell draws; the shell supplies the rest:

- `menuDescription` and `backDescription` are the app's localized accessibility descriptions.
- `onMenu` is the menu action. It receives the shell's own `ShellNavigator`, so it can push the
  settings screen onto the active tab from the first frame; no holder that captures
  `LocalShellNavigator` is needed. A lambda literal may ignore the navigator, but a stored
  `() -> Unit` does not fit the parameter's type: wrap it, `onMenu = { openMenu() }`. With
  `onMenu == null` a root shows no leading affordance (`TopBarLeading.None`).
- `centered`, `colors` and `actions` pass through to `SageTopBar`.
- `titleContent`, when set, replaces the text title and receives the top screen's reported
  `TitleBarModel?` (for example to draw a subtitle).

The title text is the reported `title` or, without one, the current tab's `navItem.label`. The
leading affordance is Back when the reported `TitleBarModel.shouldShowBack` is true, or when there
is no report and the active tab can pop (a tabless screen is always pushed, so it gets Back);
otherwise it is Menu when `onMenu` is set, else nothing. The bar's visibility is the effective
chrome's `showTopBar`, applied once by `SageNavScaffold`, which slides the bar in and out with the others;
the shell scrolls it with its own `TopBarScroll` and re-expands it on route changes, except on a
shared-pane swap, which leaves it as it is.

A screen that replaces its content without a navigation calls `ReExpandShellTopBarOnChange(contentKey)`, or a
bar that the old content had scrolled away stays away above the new one:

```kotlin
@Composable
override fun Content() {
    val showsPanes = isWide && !isReading
    ReExpandShellTopBarOnChange(showsPanes)
    if (showsPanes) Panes() else Page()
}
```

- Call it from the screen itself, beside the content and not inside one branch of it. The key should change
  only when the content is replaced, not for content that stays where it was scrolled.
- The bar comes back on each change of the key, in the time the app's animation scale gives it. The first key
  does nothing, and neither does a change in a screen that is covered or on its way out.
- The shell runs the animation, so the bar ends fully shown also when the key changes back or the screen is
  left before it is done.

## Previewing the chrome

`SageTabShellChrome` is what `SageTabShell` draws around its screens (scaffold, nav items, top bar with
its Back/Menu/nothing choice and title fallback) with every value passed in, so it needs no navigator or
view model. Use it for previews and screenshots instead of rebuilding the bar from `SageNavScaffold` and
`SageTopBar`. It fits the screenshot harness's `PreviewChrome`:

```kotlin
fun appChrome(tab: ShellTab): PreviewChrome = { title, widthClass, content ->
    SageTabShellChrome(
        navItems = appTabs.map { it.navItem },
        selectedKey = tab.key,
        widthClass = widthClass,
        topBar = rememberAppTopBarOptions(), // the ones the app gives SageTabShell
        title = title,
        fallbackTitle = tab.navItem.label,
    ) {
        content(PaddingValues(), widthClass) // the scaffold has already applied the bars' padding
    }
}
```

`title` is the screen's reported `TitleBarModel`, or null for a screen that reports none; `canPop` then
decides between Back and Menu. Taps do nothing unless `onSelect`, `onBack` or `onMenu` is passed. If the
options' `actions` or `titleContent` read `LocalShellNavigator`, provide one around the chrome. The
screens' 16 dp side margin is `SCREEN_SIDE_MARGIN` in `:common:ui:nav-scaffold`.

## Navigation

`LocalShellNavigator` is provided to the top bar and every screen:

- `push(screen)` pushes onto the active tab unless the same screen key is already on top. A push
  into a tab selected for the first time in the same frame is queued until its navigator registers.
  While it is queued, route reports to the browser are held, so on the web `selectTab(new);
  push(s)` writes one history entry, `/new/s`, and `back()` briefly runs only the shell's own
  policy (the browser is not asked first).
- `pushOrReturnTo(screen)` goes back to `screen` when the active tab's stack already holds it, else
  pushes it like `push`. See [Pages that link to each other](#pages-that-link-to-each-other).
- `pop()` pops the active tab only and returns false at its root.
- `back()` runs the shell's Back policy below, so screens and view models can run `NavigateBack`
  through the same entry point as the top-bar arrow and platform Back.
- `selectTab(key)` selects a tab; it also drops a `navigateTo` still waiting for its tab, because a
  tab tap supersedes it.
- `navigateTo(ShellTarget(tabKey, screen))` switches tab if needed, then once that tab's navigator
  registers brings its stack to `screen`: back to the topmost entry equal to `screen` when the
  stack already holds one (keeping that instance and its state), otherwise to the root with
  `screen` pushed. A null `screen` pops to the root.
- `ShellTarget` also has an optional `backStack` (root-most first, ending with `screen`'s parent):
  when `screen` is not already on the stack, `navigateTo` builds root + `backStack` + `screen` in one
  navigation so Back pops one screen at a time, skipping adjacent duplicate screen keys. When
  `screen` is already on the stack, it returns to that existing entry and keeps its stack below it
  instead of rebuilding (so browser Back/Forward to an existing deep screen keeps its state). It is
  navigation input only (decoded deep links may set it); route reports and browser encoding carry
  only the tab and top screen.
- `route` is the visible route as a `ShellTarget(tabKey, screen)`; `screen` is null at a tab root, and
  the reported screen after `ReportShellRoute` (see
  [Changing the route in place](#changing-the-route-in-place)).
  `ShellTarget` is the shell's one route type: where `navigateTo` goes, what `route` and
  `onRouteChanged` report and what the browser bridge maps to a URL.
- `canPop` reports whether the active tab's stack can pop.
- `address`, `rearrange(stack, open)` and `openInPlace(screen)` are for a list beside its open item. See
  [A list beside its item](#a-list-beside-its-item).

### Pages that link to each other

`push` looks only at the top of the stack. When page A links to B and B links back to A, pushing each time
puts a second A on the stack, and both copies share one key, so one saved state and one view model store.
Open such a page with `pushOrReturnTo`:

| Call | The page is on the stack | It is not |
|---|---|---|
| `push(screen)` | a second copy on top, unless it is the top one | pushed on top |
| `pushOrReturnTo(screen)` | back to it, closing what was above it | pushed on top |
| `navigateTo(target)` | back to it, closing what was above it | the stack is rebuilt: root, `backStack`, `screen` |

- Use `push` for a page that no page above it links to, `pushOrReturnTo` for one that may be open already,
  and `navigateTo` for a destination of its own, such as a deep link or a page on another tab.
- An entry is the page when it has the same key, or when it reports that screen as its route (see
  [Changing the route in place](#changing-the-route-in-place)). The topmost one wins, and the tab's root
  counts. It is shown as it is now, with the route it reported, although `screen` was written without it.
- Already on top, nothing happens. Before the tab's navigator is registered the call is queued as a `push`
  is, and the stack is looked at then.
- The default body in the interface only calls `push`, so an app's own `ShellNavigator` in a test needs no
  change.
- **In the browser** a return adds a history entry with the page's address now, as `navigateTo` does when
  it returns to an entry. After A, B, A the entries are A, B, A. Back, the browser's or the shell's, then
  goes to B, the page the link was on, and not to what is below A on the stack. The return closed B, so B
  opens anew from its address, with the stack its decoded target gives. Forward goes to A again. On a host
  without a browser, Back leaves A for what is below it.

### A list beside its item

At `EXPANDED` an app can show a list beside its open item, and as two pages when narrower. In a wide window the
two are one page with one history entry; in a narrow one each has its own. The app keeps which item is chosen
and when a list is ready to show it. The shell keeps the stack, the address and the history entries.

An item says which list it belongs to:

```kotlin
data class NoteScreen(val id: String) : ShellItemScreen, SharedListPaneScreen {
    override val key: String get() = "note/$id"
    override val listScreen: Screen? = null // the tab's root
    override val listPaneKey: String = "notes"
    // isPageWhenWide = true for an item that stays a page of its own in a wide window
}
```

The list and its items run one rule while they are on top: when they enter, when the width changes and when the
browser applies an address.

```kotlin
val navigator = LocalShellNavigator.current
LaunchedEffect(screen, isTop, isWide, navigator.address) {
    if (!isTop) return@LaunchedEffect
    // Followed once. Ignore an address that names neither this list nor its items.
    val address = navigator.address?.takeIf { it.target.tabKey == "notes" && it.take() }
    when {
        screen is NoteScreen && isWide -> {
            viewModel.chooseAndAwait(screen.id) // the list never shows without its item
            navigator.rearrange(emptyList(), open = screen)
        }
        screen is NoteScreen -> navigator.rearrange(listOf(screen))
        else -> {
            if (address != null) viewModel.choose((address.target.screen as? NoteScreen)?.id)
            if (!isWide) viewModel.chosen?.let { navigator.rearrange(listOf(NoteScreen(it))) }
        }
    }
}
// In the list: the chosen item's address while it is beside the list.
ReportShellRoute(chosen?.takeIf { isWide }?.let(::NoteScreen) ?: NotesRoot)
```

An app also clears the choice when the person goes back to a narrow list, so that the list doesn't open it again.

- **`rearrange(stack, open)`** puts `stack` above the tab's root. Nothing new opens, so the address stays and there
  is no entry for it. Screens already on the stack keep their instance. `open` is what the new top screen shows, as
  if it had called `ReportShellRoute`. A list that becomes a page again shows what it last reported when no item was
  beside it, such as a filter, or itself.
- **The list's entry.** In a narrow window an item gets its list's entry behind it, once, when its list is right
  below it in `stack` and either the item was beside the list until now or its entry was last shown in a wide
  window. An item opened in a narrow window, or from a link there, keeps its history. The entry gets the address the
  list shows by the rule above, so a filtered list keeps its filter even when the item's address replaced it.
- **An item of an item** shares the page of the outermost list: the shell follows `listScreen` until a screen that
  isn't beside its own list.
- **Choosing in a wide window** rewrites the entry, whether the list reports the item or pushes its screen. An item
  with `isPageWhenWide` gets an entry.
- **`address`** is the last address the browser applied, a new `ShellAddress` each time, also when it names what is
  on top already. `from` is what was shown before. `take()` is true once. It is null without a browser.
- **`openInPlace(screen)`** is for an app whose open page is the screen itself, with no selection: another row
  replaces the top screen and its entry. If the entry behind is that page already, by the address it reports now,
  it goes back to it. If that page isn't on the stack, as after a reload, the screen passed in is shown for it rather
  than one made from its address, so it keeps what the address doesn't say. This is for that one arrival: it is
  forgotten when the browser arrives elsewhere, or another navigation or a tab switch comes first.
  Pages are told apart by screen key: if the screen shown has another address, such as another option, the entry is
  rewritten to it and the entries ahead stay.
  The browser goes back a moment later. A second call before that doesn't go back again, and the last one counts:
  another page then opens in the place of the first once that is reached, which shows for a frame. After the shell's
  own `back()` only a call for the page it goes to joins it; another page opens at once and is left on arrival.
- **From a screen**, `rearrange` and `openInPlace` only work while that screen is on top, because one that is being
  left still runs its effects. So each screen's `LocalShellNavigator` is an instance of its own that knows its
  screen; the top bar has the shell's. While the tab's navigator isn't registered they wait, and leaving the tab drops them.

Limits:

- Adding the list's entry drops the entries ahead, as any new entry does.
- An entry written by an older version doesn't say what is behind it. Narrowing on one adds the list's entry, which
  may be there already. After a reload, a jump of several entries can have the same effect (see
  `:common:web-shell`).
- "Last shown in a wide window" is not kept over a reload. An item reached with Back in a narrow window then keeps
  its history until the window is resized on it.
- A list's own address is known from its reports. After a reload on the item, or when a filtered list was opened by
  its address as a screen of its own, the list hasn't reported the filter: the added entry gets the plain list's
  address, also when a filtered list is behind already.
- A filter changed while an item is beside the list can't be reported then. The list's entry keeps the filter from
  before, and is rewritten when the list reports the new one after Back.
- Narrowing on an item of an item adds only the entry of its direct list, not those of the lists above that.
- A `BrowserNavigation` that wraps the bridge must pass on `depth` and `behind`, or the list's entry is added again
  on every narrowing.

### Screen keys and equality

- A screen's key is its Voyager identity: its saveable state, its per-screen ViewModel store
  (`WithPerScreenViewModelStore`), the left-the-stack signal and the `push` double-tap guard all go
  by key, as do route reporting and chrome requests. A parameterised screen's key **must include
  its arguments** (see `CODING_STANDARDS.md`, "Routes and URLs come from one pure codec"): two
  arguments of one destination with a shared key would share one store and one saveable state. For
  example, `Detail(1)` and `Detail(2)` have different keys (`detail/1`, `detail/2`), so they can sit
  on one stack with separate state.
- `navigateTo` and browser `popstate` match stack entries by `equals` (screen equality), so a
  decoded target equal to an entry returns to that entry and keeps its instance and state. Give
  parameterised screens value equality (a data class) so a decoded target equals the instance on
  the stack; a target equal to no entry rebuilds the stack as root plus that screen.
- `ShellTarget` compares by `Screen` equality, and `route` reports a tab's root as `screen = null`.
- The same screen (same key) may be pushed on several tabs. A tab switch composes both tabs for the
  length of its animation, so the shell keys each screen's saved state by its tab as well: every tab's
  copy has its own, and its own per-screen `ViewModelStore`. One limit remains: a Voyager `Navigator`
  nested inside such a screen still saves by its own screens' keys, so those must differ between the
  tabs.
- A screen popped and pushed again before its slide ends is the same screen: it keeps its state and
  view model.
- One screen's key may begin with another's (`item/1` and `item/10`): the shell keeps its screens' saved
  state in a holder of its own and matches whole keys, where Voyager would drop both on a pop.

Screen push/pop slides horizontally, with the motion of Voyager's `SlideTransition`. A screen that
implements Voyager's `ScreenTransition` is not honoured: it slides like any other. Tab changes play
SAGE's `tabSwitchTransition` with `tabSwitchSpec(LocalAnimationScale.current)`. Each screen is
wrapped in `WithPerScreenViewModelStore`.

At `WidthClass.EXPANDED`, two screens that implement `SharedListPaneScreen` with the same
`listPaneKey` swap without a slide on push, pop and browser Back and Forward: the list pane beside
the changing detail keeps its place. On that swap the top bar is left as it is (a collapsed bar
stays collapsed, and a re-expansion still running completes); every other route change re-expands it
as before. The slide and the top bar use the same shared-pane decision. Different keys, a screen without the interface on either side, and
every width class below `EXPANDED` slide as before. Screen keys, saved state, view models and the
`inert` guard on the leaving screen are unchanged.

A screen that is sliding out, or on a tab that is being left, takes no taps, no Enter or Space and no
clicks from an accessibility service, so a second quick press on its own back button cannot pop another
screen or leave the app. On Android and the desktop, services do not find its controls at all; test
finders still do. While it is there, no scrolling moves the top bar either: its list may still be flinging, or
bringing a focused row into view, and the bar belongs to the arriving screen. The arriving screen's own list
collapses the bar once the transition is over. Presses not blocked:

- **Windows and Linux:** a screen reader's click on a control that it already held.
- **macOS:** the same, if no service has asked Compose for a control's role in the last five minutes.
- **Web:** any service click. The controls stay in the page until Compose next updates its accessibility
  elements after the screen is gone.
- **Dialogs, popups and menus** that the screen opened: each has a root of its own, so taps, keys and
  service clicks in it still work.

### A tab's shared view model

A plain `viewModel()` or `metroViewModel()` in a screen resolves that screen's own store, so a
screen pushed onto a tab never sees its root's view model. When the root owns state that a pushed
screen reads or changes (a list root's selection whose detail is pushed as its own screen at narrow
widths, say), both screens ask for the tab's shared store with `shellTabViewModelStoreOwner()`:

```kotlin
// In the root and in the pushed detail screen alike:
val owner = shellTabViewModelStoreOwner()
CompositionLocalProvider(LocalViewModelStoreOwner provides owner) {
    val viewModel = metroViewModel<CatalogViewModel>() // the same instance in both screens
}
// Or directly: viewModel(viewModelStoreOwner = owner) { CatalogViewModel() }
```

There is one shared store per tab, held by the shell above the tab's stack and scoped to the tab's
root (through `rememberScreenScopeViewModelStoreOwner` in `:common:ui:voyager`). It lives as long
as the root: across pushes and pops, recomposition and tab switches (the tab reopens at its root
and keeps the store), and on Android across Activity recreation. It is cleared once when the root
is disposed. Each tab has its own; screens use it only when they ask for it, so per-screen view
models are unchanged. Only call it inside a `ShellTab`'s content.

The shell provides its own Voyager `NavigatorSaver` for the outer `TabNavigator` and each tab's
inner `Navigator`, but restores Voyager's `defaultNavigatorSaver()` inside their content. A nested
Voyager `Navigator` in a screen, the top bar or the bottom overlay therefore saves and restores its
own stack normally instead of picking up the shell's tab-key or reset-on-entry saver.

### The re-entry rule

A tab switch never pops the outgoing tab: it stays intact while the exit animation plays and is
marked to reopen at its root the next time it is composed, so the pop is never visible and popped
screens release their view models the normal way. Re-tapping the selected tab pops it to its root in
place, because that tap's whole point is the reset. A tab selected again while its own exit
animation is still running is revived as it was, stack included, and its reset mark is dropped so
a later state restore can't apply it. Reopening at the root releases the screens above it as popping
them would, including their saved state in this tab; the root's saved state stays, and so do the state
and view models of other tabs' copies of those screens. The pending
reset set is saved with `rememberSaveable`, so a process restore or recreation keeps the same policy.

A tab that the host takes out of `tabs` is released once it is off screen: its screens' view models, its
shared store and its saved state. If it comes back it starts fresh. On Android, a tab last shown before
the Activity was recreated loses its saved state the same way, but its view models are only cleared
when the tab is next opened or the Activity finishes. The same goes for a screen popped just before its
tab was left, if the Activity is recreated while that switch still animates. A shell on a screen of another navigator is
released with that screen, if the screen is wrapped in `WithPerScreenViewModelStore`.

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
| at the home tab root | `Outer` | call `onOuterBack` (Android system Back: left to the system) |

`SelectHome` goes through the normal tab switch, so the tab being left is marked to reopen at its
root on the next entry. `onOuterBack` is the host's Back behaviour above the shell for Back that
reaches the shell at the home root: desktop Back input, the web, and an explicit
`ShellNavigator.back()`. On Android, system Back at the home root never reaches the shell: it goes
to the system, which plays predictive back-to-home and finishes the activity.

### Platform Back wiring

`LocalShellPlatformBack` is the platform's whole-window Back input (`ShellPlatformBack`). The
shell calls `Handler(enabled = shellPlatformBackEnabled(…), onBack = back)` and wraps its root with
`wrap(modifier, back)`. `enabled` is true only at a non-home tab root (`SelectHome`): while the
active tab can pop, Voyager's inner `Navigator` pops the pushed screen itself, and at the home root
Back is left to the system.

- **Android:** default `BackHandler` from `activity-compose`, enabled only at a non-home tab root.
  At the home root the system handles Back, so predictive back-to-home works.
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

`onRouteChanged(ShellTarget)` fires once for the initial route and once for each visible route
change, keyed by the tab and top screen keys (with a fallback to the current tab's root while a
tab composed for the first time has not registered its navigator yet). The shell also owns the
`TopBarScroll` and brings the bar back on the same key.

### Changing the route in place

A screen whose content changes to what another address names, without a navigation, says so with
`ReportShellRoute(screen)`: a list with a filter that is part of its address, or a viewer swiped to its
next item.

```kotlin
data class CatalogScreen(val filter: String? = null) : Screen {
    override val key: String get() = "catalog/$filter"

    @Composable
    override fun Content() {
        val viewModel = catalogViewModel(filter) // holds the filter chosen since
        ReportShellRoute(CatalogScreen(viewModel.filter))
        // ...
    }
}
```

The screen on the stack does not change: it keeps its key, state and view models. `ShellNavigator.route`
gives the reported screen, and on the web the current history entry is rewritten, never added, so one
Back still leaves.

- **What to report.** A screen of the same destination, with value equality, equal to what the app's codec
  decodes from its address. Report the calling screen itself, or the tab's root, when it shows its original
  content again. Don't report from a screen that has no address of its own: the current history entry then
  belongs to the screen below it.
- **When it counts.** Only while the caller is the active top screen and no navigation is waiting. A report
  from a covered or outgoing screen is ignored and made again when that screen is back on top. An equal
  report writes nothing.
- **How long it lasts.** The last report is kept while its screen is on the tab's stack, also when covered,
  and is saved and restored with the shell. The reported screen must therefore be as saveable as the
  screens on the stack. It is forgotten when the screen leaves the stack.
- **Coming back.** `navigateTo` and browser Back and Forward match an entry by the route it has now, so the
  address a screen reported returns to that screen with its state. When a screen reports the address of one
  below it, Back from the upper one leaves it. **Limit:** the shell knows a history entry only by its
  address. A jump of several entries, from another screen above both, shows the topmost screen with that
  address, which may not be the one whose entry was jumped to.
- **The original address.** A target equal to the screen as it was opened, when no entry has that route now,
  returns to it too, as it is: still showing what it reported. The address then follows the screen, so an
  entry with the original address is rewritten. (A fresh copy would have the same key, and so the same saved
  state.) A null target from the app always goes to the tab's root.
- **A reload** opens the reported screen as any other address would.
- **Screen views.** `onRouteChanged` does not run for a report. When the shell later returns to the screen it
  runs as usual and gives the reported route, so an app that maps routes to screen types counts one view per
  visit. An app that observes `ShellNavigator.route` instead does see each change.

## Browser history and deep links

On the web the URL follows the shell's active route, browser Back/Forward move through tabs and
pushed screens, and loading a URL opens the matching tab and screen. The shell talks to
`:common:web-shell`'s Compose-free `BrowserNavigation<R>` contract; the app supplies the URL codec.

### Route type and codec

The shell's route type for the bridge is `ShellTarget(tabKey, screen)`: the active tab's key plus
its top pushed screen, or `null` at the tab's root (exactly `ShellNavigator.route`). The app
maps it to and from a URL; `null` (or a throw) from `encode` writes no URL, and an undecodable URL
falls back to the bridge's fallback target.

### Providing the bridge

A host with a URL bar builds a `BrowserHistoryBridge` over `WindowHistory` and provides it with
`LocalShellBrowserNavigation` around `SageTabShell`; Android and desktop provide nothing (`null`),
and without it the shell behaves exactly as before.

```kotlin
@Composable
fun WebApp() {
    val bridge = remember {
        BrowserHistoryBridge(
            history = WindowHistory(),
            stateTag = "my-app",
            encode = ::encodeTarget,   // ShellTarget -> "/tab" or "/tab/screen"
            decode = ::decodeTarget,   // URL -> ShellTarget?
            fallback = ShellTarget("home"),
        )
    }
    CompositionLocalProvider(LocalShellBrowserNavigation provides bridge) {
        SageTabShell(tabs = tabs, widthClass = widthClass, topBar = topBar)
    }
}
```

With a bridge provided, `SageTabShell`:

- calls `onShellReady(…)` with a private adapter (the bridge's `ShellNavigation<ShellTarget>`, kept
  off the public `ShellNavigator`) once the shell exists and `onShellDisposed()` on dispose, so the
  bridge applies the loaded URL and rewrites it canonically;
- reports each route change (`ShellNavigator.route`) with `push = !replaceNextReport`, so a tab tap
  or screen push adds one entry, while an in-app Back rewrites the current entry. Reports are
  suppressed while a navigation is pending (a `navigateTo`, `popstate` or startup URL switching
  tabs waits one frame for the target tab's navigator), so no duplicate entry is pushed; the report
  runs again once the navigation settles, so a `navigateTo` another tab's root still adds its entry;
- opens the home tab's root for an entry whose tab is not in `tabs` (any more) and rewrites that entry,
  whether it is the loaded URL or one reached with Back or Forward. An app's own
  `navigateTo` with an unknown tab key does nothing;
- lets the browser own Back first: `ShellNavigator.back()` (the top bar's Back arrow, platform Back
  and screen/view-model `back()` all run it) asks `onBackRequested()` while no external target is
  pending. When the browser has an app entry behind the current one it calls `history.back()` and
  the resulting `popstate` drives the shell; otherwise the shell's pop policy runs and marks the
  next report as a replace. A screen whose route has no URL has no entry to leave, so the shell closes it
  itself. The browser's own Back button can't be caught there: it leaves the entry of the screen below.

Because Back is browser-first on the web, the [Back policy](#back-policy) only runs when no app
entry is behind the current one. In particular the "non-home tab root → home tab" rule is skipped
whenever there is history to walk: Back at a tab root returns to whatever entry came before it
(another tab, or a pushed screen in another tab), as browser Back would, rather than to the home tab.

### Native deep links

A native deep link (an Android intent or desktop launch argument) is a one-shot `ShellTarget`
request. The host offers it through a `ShellDeepLinkSource` and the app calls `ShellDeepLinkEffect`
with that source and the shell's navigator; the effect applies each pending target once through
`navigateTo` and consumes it so a recreated host cannot replay it:

```kotlin
@Composable
fun AppShell(deepLinks: ShellDeepLinkSource, navigatorHolder: NavigatorHolder) {
    ShellDeepLinkEffect(deepLinks, navigatorHolder.navigator)
    SageTabShell(/* ... */)
}
```

- `ShellDeepLinkSource` has `pending: StateFlow<ShellTarget?>` and `consume(applied)`. `consume`
  takes the applied target so an offer made while that target is being applied is not cleared:
  only a pending target equal to `applied` is consumed (compare-and-set).
- `MutableShellDeepLinkSource(initial)` is the source the host sets. `offer(target)` ignores null,
  because a plain launcher intent must not clear an unconsumed link. Offer on the main thread, where the
  effect applies and consumes.
- An Android host offers the intent's link in `onCreate` only when `savedInstanceState` is null and
  the intent lacks `FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY`: reopening a finished Activity from Recents
  delivers the original link again. A link sent to the running Activity arrives in `onNewIntent`.
- `ShellDeepLinkEffect(source, navigator)` collects `pending`, calls `navigator.navigateTo(target)`
  for each non-null target and then `source.consume(target)`. It does nothing while either `source`
  or `navigator` is null, so a host above the shell can pass a holder that is null until the shell
  supplies its navigator. A root screen can call it with `LocalShellNavigator.current` instead; the
  app passes its source itself, and there is no CompositionLocal for it.

## Tests

`jvmTest` covers the pure decisions (`selectedNavKey`, `tabTapFor`, `activeScreenFor`,
`shellRouteFor`/`shellRouteKey`, effective chrome and title, top-bar title and leading,
`shellBackActionFor`, the replace-report flag, the active-tab navigator's saver and the tab
navigator's key-only saver) in `TabShellPolicyTest`, and drives the real shell with
`runComposeUiTest` in `SageTabShellTest` (including the Back policy through the top bar, platform
Back, `ShellNavigator.back()` and a desktop `backKeys` flow) and in `SageTabShellBrowserTest` (the
real `BrowserHistoryBridge` over a fake `BrowserHistory`: startup URL, history entries, external
navigation, in-app Back, popstate and Forward). `SageTabShellRouteReportTest` drives
`ReportShellRoute` over the same bridge. `SageTabShellSideBySideTest` runs a small app with a list, its items and
their parts (`SideBySideTestApp`) over it, across widths, reloads, tabs and covering screens, and calls that come
from a screen being left or wait for a tab. `ShellHistoryTest` and `ShellEntryOwnerTest` check which entries are
written and which reports are due without a composition. `SageTabShellTabListTest` changes the `tabs` list
under the shell (a new label, other tab keys, a removed selected tab, a navigation still waiting). `SageTabShellSharedListPaneTest` checks the
no-slide swap of equal `listPaneKey` screens on push, pop and browser Back and Forward at
`EXPANDED`, and that other keys, a missing key and the `COMPACT` and `MEDIUM` widths still slide.
`SageTabShellSharedListPaneScrollTest` swipes a list to collapse the bar, then drives a scrolled
list pane with a caller-owned `ListScrollPosition` across a push and a pop frame by frame, checking
that the bar stays collapsed and the rows' bounds never move; it also checks that a quick push and
pop leaves the earlier list writing and the next push opens at its place.
`SageTabShellSharedScreenTest` puts one
screen on two tabs and switches with the clock paused mid-animation, back and forth, and checks
saved state and view models across covering, popping, a push during a pop's slide, a tab reset and a
recreated host. `SageTabShellReleaseTest` removes hidden and selected tabs and brings them back, and
pops a shell that sits on another navigator's screen. `SageTabShellExitingInputTest` taps a screen
again while it slides out or its tab is being left, and the nav bar meanwhile. `SageTabShellTopBarTest`
navigates while the outgoing list still scrolls and checks the top bar. `SageTabShellContentChangeTest` changes a
screen's content in place under a collapsed bar. `ServiceClickSpec` does
the same as an accessibility service would, through each platform's own entry points:
`ServiceClickDesktopTest` and `ServiceClickDeviceTest`.
`SageTabShellEditTextTest` leaves a tab with an open edit row and comes back. `ShellTabViewModelStoreTest` drives the
real shell to check that a pushed screen resolves its root's shared view model, that it survives
pops, recomposition and a tab switch, that each screen keeps its own per-screen view model and that
two tabs get two shared stores. `StateRestorationTester` is not implemented on the JVM host, so the
reset-on-entry saver and the tab navigator's saved-state saver are tested directly, and the
recreated host above uses its own `SaveableStateRegistry`. `SageTabShellMenuTest` taps Menu on the
first frame and after a tab switch. `SageTabShellChromeTest` renders the chrome with no shell around
it, in the harness's `PreviewChrome` shape. `SageTabShellBarsTest` watches screens with different bars, frame
by frame, as one replaces the other, and two that share a list pane. `ShellDeepLinkSourceTest` checks the source queue and
`SageTabShellDeepLinkTest` drives the real shell through `ShellDeepLinkEffect`: a pending target
before opening, an offer later, a recreated shell not replaying a consumed link, and a second offer
made while the first is being applied.

`androidDeviceTest` compiles the same specs, where they run in a real Activity and so on the Android
screen store, and adds `SageTabShellActivityTest`, which recreates its Activity, and
`ServiceClickDeviceTest`, which must also run after every Compose update: what it checks rests on a
semantics key that Compose marks for internal use. Run them on a connected
device with `./gradlew :common:ui:tab-shell:connectedAndroidDeviceTest`; the gate does not. A spec that
needs the desktop (`SageTabShellDesktopTest`: the window's back keys and keyboard focus;
`ServiceClickDesktopTest`: AWT's accessible objects) lives in
`src/jvmTest/desktopOnly`. A shared spec that types and then taps the nav bar keeps the soft keyboard
closed, as `SageTabShellEditTextTest` does with `InterceptPlatformTextInput`: on a device it may push the
bar up, in real time and not on the test clock.

## Module facts

- **Plugin:** `sage.kmp` + `sage.kmp.js` + `sage.compose.kmp` + `sage.compose.uitest`
- **Targets:** Android, JVM, JS
- **SAGE/module dependencies:** `:common:ui:nav-scaffold`, `:common:ui:composables`,
  `:common:ui:components`, `:common:web-shell`, `:common:coroutines` (`api`); `:common:ui:voyager`
  (`implementation`);
  Voyager `navigator` and `tab-navigator` (`api`);
  `androidx-lifecycle-viewmodel` (`api`: `shellTabViewModelStoreOwner()` returns its type); `jvmMain`:
  `:common:ui:desktop-window` (`implementation`) and coroutines (`api`); `androidMain`:
  `androidx-activity-compose` (`implementation`)
- **Tests:** `TabShellPolicyTest` (pure decisions), `ShellDeepLinkSourceTest`, `SageTabShellTest`,
  `SageTabShellRouteReportTest`, `SageTabShellSideBySideTest`, `SageTabShellGoingBackTest`,
  `ShellHistoryTest`, `ShellEntryOwnerTest`,
  `SageTabShellTabListTest`, `SageTabShellSharedListPaneTest`, `SageTabShellSharedListPaneScrollTest`,
  `SageTabShellSharedScreenTest`, `SageTabShellContentChangeTest`, `SageTabShellMenuTest`,
  `SageTabShellChromeTest`, `SageTabShellBarsTest`, `SageTabShellDeepLinkTest`, `SageTabShellBrowserTest` and
  `ShellTabViewModelStoreTest` (Compose UI on the JVM)

# `:common:ui:voyager`

> The two pieces of screen plumbing that need [Voyager](https://voyager.adriel.cafe): a per-screen
> `ViewModelStore` and the effect that feeds a screen's foreground lifecycle to its view model.

An app that does not navigate with Voyager should avoid both `:common:ui:voyager` and
`:common:ui:tab-shell` (which also depends on Voyager), so it does not inherit it. Targets: Android,
JVM and JS.

## `WithPerScreenViewModelStore(screen) { ... }`

Wrap each pushed screen's content in it, so `viewModel()` resolves one instance per screen:

```kotlin
class DetailScreen(private val id: String) : Screen {
    override val key: ScreenKey = "detail-$id"

    @Composable
    override fun Content() = WithPerScreenViewModelStore(this) { DetailRoute() }
}
```

On every target the store lives while the screen is in its back stack, including while another
screen covers it, and is cleared exactly once when the screen is popped. Pushing the screen again
builds a fresh view model.

- **Android scopes the store to the hosting Activity (or Fragment view) and the screen's slot in its
  navigator.** It is not a passthrough to Voyager's per-screen owner: Voyager keeps that owner in a
  process-wide map keyed by `screen.key` alone, so when an Activity is relaunched in the same
  process (`FLAG_ACTIVITY_CLEAR_TASK`), the finishing Activity's teardown would clear the new
  Activity's view models mid-load. Each host keeps its own stores in a view model in its own
  `ViewModelStore`, so they survive Activity recreation and are cleared when that host finishes for good.
  The host is whatever the `ComposeView`'s view tree names as `ViewModelStoreOwner` and
  `LifecycleOwner`; when the view tree has neither, the wrapper falls back to Voyager's own owner.
- The wrapper also provides the screen's `LocalLifecycleOwner` (resumed while shown, created while
  covered) and `LocalSavedStateRegistryOwner`, replacing Voyager's for `content`. Every screen's
  saved state, covered ones included, is written when the host saves its state or stops (an
  Activity saves before stopping below API 28 and after from 28), and restored after process death.
- Voyager's "screen left the stack" signal is keyed only by `screen.key`, so on Android it only releases
  stores whose own navigator has dropped the screen. The same screen in another tab, hidden or not, or
  in another Activity keeps its store. Each navigator's stores are also checked whenever one of its
  screens shows or hides, and released when Voyager disposes that navigator. `ScreenStoreRouter` in
  `HostScopedScreenStore.kt` has the rules.
- A navigator with `disposeSteps = false`, as Voyager's `TabNavigator`, keeps the store of a screen it
  replaced until the navigator goes, on every target.
- On JVM and JS `NavigatorScreenStores` keeps the store by navigator and `screen.key`, and clears it
  when Voyager disposes the navigator for good.
- On every target a popped screen's store is cleared once the screen has left composition, so after its
  exit animation. A screen pushed again before that animation ends keeps its store.
- Clearing a screen's store also clears those of the navigators nested in that screen. Voyager does
  not dispose all of them: it leaves out the ones inside a nested tab navigator.
- **Within one navigator, `key` defines "the same screen".** Two arguments of one destination need
  two keys, or they share a store. The same key in two navigators (say one detail screen pushed in
  two tabs, or shown in two desktop windows) gets a store in each, like each tab's own saved UI state.

**Two `ComposeView`s in one Activity can give their navigators the same key**, since Voyager derives it from
the position in the composition. On Android their stores stay apart only while both navigators are already
showing a screen. When both first appear in the same frame, while one is on a hidden tab, and after an
Activity recreation, one can take the other's stores for its own and clear those not in its stack. Give
each `Navigator` a `key` of its own there.

**Removing a tab from `SageTabShell` does not dispose the Voyager `ScreenModel`s in it.** Its view models
and saved state are released, but a model an app made with `rememberScreenModel` lives on, and the tab
finds it again if it comes back. Voyager can only dispose one by screen key, which another tab or
window may be using.

What this does not cover, because it is Voyager's and still process-wide by key: an app calling
Voyager's `rememberScreenModel` or `LifecycleEffectOnce` directly, navigator-scoped screen models,
and anything that reads `LocalLifecycleOwner` between the navigator and this wrapper (it sees
Voyager's owner). Disposing a screen also makes Voyager drop the screen models, and in the same
navigator the `saveableState`, of every screen whose key begins with the disposed one's (`item/1` and
`item/10`). The stores here match whole keys and `:common:ui:tab-shell` keeps its screens' saved state
itself; with a bare `Navigator`, end a key's arguments with a character they cannot contain. Every
target's store reads Voyager's `@InternalVoyagerApi` `Navigator.key`, the one identity a navigator
keeps when it is restored as a new instance, so a Voyager upgrade should re-run this module's tests.

## `rememberScreenScopeViewModelStoreOwner(screen)`

A second store for `screen`, separate from its per-screen one, that other screens of the same
navigator can use: typically a stack's root, whose view model a screen pushed above it shares.
Call it inside the navigator, above the per-screen content (not inside `screen`'s own content,
which leaves composition while another screen covers it), and resolve the shared instance with
`viewModel(viewModelStoreOwner = owner)` or by providing `owner` as `LocalViewModelStoreOwner`:

```kotlin
Navigator(ListRoot) { navigator ->
    val shared = rememberScreenScopeViewModelStoreOwner(ListRoot)
    CompositionLocalProvider(LocalSharedOwner provides shared) {
        CurrentScreen() // each screen still wraps itself in WithPerScreenViewModelStore
    }
}
```

It follows the per-screen store's rules: on Android it is per host and navigator slot (its slot is
saved where it is called) and survives Activity recreation; on JVM and JS it is
per navigator. It is cleared once, with `screen`'s own store, when `screen` leaves the stack. `:common:ui:tab-shell` uses it for each tab's root and exposes it as
`shellTabViewModelStoreOwner()`.

## `ScreenLifecycleEffect(actionSink)`

Sends `SageAction.Resume` when the screen becomes resumed (entering composition while resumed,
window focus or app foreground returning) and `SageAction.Pause` when the host pauses or the screen
leaves composition. Each Resume has one Pause: leaving composition while already paused sends none,
and a replaced `actionSink` pauses the old one and resumes the new one.

The host provides the owner it wants observed:

```kotlin
CompositionLocalProvider(LocalScreenLifecycleOwner provides platformLifecycleOwner) { /* screens */ }
```

With no `LocalScreenLifecycleOwner` the effect does nothing, so screens render in isolated tests and
previews.

## Tests

`jvmTest` drives the real Voyager `Navigator` and the effect through Compose UI tests
(`runComposeUiTest`) on the desktop host. `HostScopedScreenStoreTest` runs the Android store with
stand-in hosts: two hosts alive at once where one finishes, host recreation, a Fragment-style view
coming back, a destroyed host that must not be retained, one key in two navigators, two navigators with
one key, saving covered screens, pops, a screen pushed again during its
exit, a tab reset while another tab's pop slides, nested navigators, and a root's screen-scope
store set up beside its own one. The specs also compile into
`androidDeviceTest`, which adds `ActivityRelaunchTest`: two real Activities, a `CLEAR_TASK`
relaunch in one process, through the public wrapper. `TabShellHostStoreTest` runs the real
`SageTabShell` on the Android store with a stand-in host per shell: tab resets and removed tabs, with
the same screens open in another tab or host. Device tests run instrumented only; the JS
actual is the same code as JVM and has no test here.

## Module facts

- **Plugin:** `sage.kmp` + `sage.kmp.js` + `sage.compose.kmp` + `sage.compose.uitest`
- **Targets:** Android, JVM; JS when built with `-Psage.js`
- **Source sets:** `commonMain`, `androidMain`, `jvmMain`, `jsMain`; `jvmTest`, `androidDeviceTest`
  (which also compiles `jvmTest`'s specs)
- **Dependencies:** `:common:appcomm`, Voyager's screen model and `androidx-lifecycle-viewmodel` (all
  `api`: in public signatures); Voyager's
  navigator and AndroidX lifecycle for Compose (`implementation`)

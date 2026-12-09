# `:common:ui:voyager`

> The two pieces of screen plumbing that need [Voyager](https://voyager.adriel.cafe): a per-screen
> `ViewModelStore` and the effect that feeds a screen's foreground lifecycle to its view model.

This is the only SAGE module that depends on Voyager, so an app that does not navigate with it does
not inherit it. Targets: Android, JVM and JS.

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

- **Android scopes the store to the hosting Activity and `screen.key`.** It is not a passthrough to
  Voyager's per-screen owner: Voyager keeps that owner in a process-wide map keyed by `screen.key`
  alone, so when an Activity is relaunched in the same process (`FLAG_ACTIVITY_CLEAR_TASK`), the
  finishing Activity's teardown would clear the new Activity's view models mid-load. Each Activity
  keeps its own stores in a view model in its own `ViewModelStore`, so they survive rotation and are
  cleared when that Activity finishes for good. The wrapper also provides the screen's
  `LocalLifecycleOwner` (resumed while shown, created while covered) and
  `LocalSavedStateRegistryOwner` (restored after process death), replacing Voyager's for `content`.
  Voyager's "screen left the stack" signal is keyed only by `screen.key`; `ScreenStoreRouter` in
  `HostScopedScreenStore.kt` documents how it is attributed to a host. Without view-tree owners
  (no Activity) it falls back to Voyager's owner.
- On JVM and JS the store hangs off a Voyager `ScreenModel` keyed by `screen.key`.
- **Within one host, `key` defines "the same screen".** Two arguments of one destination need two
  keys, or they share a store.

What this does not cover, because it is Voyager's and still process-wide by key: an app calling
Voyager's `rememberScreenModel` or `LifecycleEffectOnce` directly, navigator-scoped screen models,
and anything that reads `LocalLifecycleOwner` between the navigator and this wrapper (it sees
Voyager's owner). On JVM and JS, two windows showing the same keys would share a store.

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
stand-in hosts: two hosts alive at once where one finishes, a rotation, and pops. The Android actual
only finds the host in the view tree, and the JS actual is the same code as JVM; neither is exercised
by a host test here (the specs also compile into `androidDeviceTest`, where the public wrapper takes
the Android path).

## Module facts

- **Plugin:** `sage.kmp` + `sage.kmp.js` + `sage.compose.kmp` + `sage.compose.uitest`
- **Targets:** Android, JVM; JS when built with `-Psage.js`
- **Source sets:** `commonMain`, `androidMain`, `jvmMain`, `jsMain`; `jvmTest`
- **Dependencies:** `:common:appcomm` and Voyager's screen model (both `api`: in public signatures); Voyager's
  navigator and AndroidX lifecycle for Compose (`implementation`)

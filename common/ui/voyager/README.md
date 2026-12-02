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

- Android is a passthrough: Voyager already provides and retains a per-screen owner there.
- On JVM and JS the store hangs off a Voyager `ScreenModel` keyed by `screen.key`. It lives while the
  screen is in the back stack, including while another screen covers it, and is cleared exactly once
  when the screen is popped. Pushing the screen again builds a fresh view model.
- **`key` defines "the same screen".** Two arguments of one destination need two keys, or they share
  a store.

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
(`runComposeUiTest`) on the desktop host. The Android actual is a one-line constant and the JS actual
is the same code as JVM; neither is exercised by a test here.

## Module facts

- **Plugin:** `sage.kmp` + `sage.kmp.js` + `sage.compose.kmp` + `sage.compose.uitest`
- **Targets:** Android, JVM; JS when built with `-Psage.js`
- **Source sets:** `commonMain`, `androidMain`, `jvmMain`, `jsMain`; `jvmTest`
- **Dependencies:** `:common:appcomm` and Voyager's screen model (both `api`: in public signatures); AndroidX
  lifecycle for Compose (`implementation`); tests use Voyager's navigator

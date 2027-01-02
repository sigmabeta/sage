# `:common:ui:desktop-window`

> The window plumbing every Compose Desktop app repeats: a window size that survives restarts, Back
> from the keyboard and the mouse side button, window focus as a flow and a lifecycle, closing the
> splash, the window's icon, and opening a link in the browser.

Plain JVM; it depends on Compose Desktop, `:common:storage:common`, AndroidX lifecycle and coroutines, and
nothing else. Arrow-key focus is not here: it also serves the browser build, so it lives in
`:common:ui:keyboard-focus`.

## Persisted window size

```kotlin
Window(
    onCloseRequest = ::exitApplication,
    state = rememberPersistedWindowState(
        storage = storage,
        defaultSize = DpSize(1000.dp, 800.dp),
        keys = WindowSizeKeys("window.width", "window.height"), // the default
    ),
) { /* ... */ }
```

- The size is read from `Storage` when the state is built, before the platform window exists, so the
  window opens at its saved size with no jump. The position stays the platform's.
- **The stored value is a contract.** Width and height are whole dp (rounded) stored with
  `saveInt` under `keys`; a window shows `DpSize(value.dp, ...)`. The keys and `defaultSize` are
  parameters, so an app can keep what it has stored.
- Only a floating, un-minimized window is saved. Maximized, fullscreen and minimized windows report
  the screen's bounds or whatever the platform does, and saving those reopens the next launch as a
  floating window the size of the display.
- A size is never saved or restored if it is zero or less in either dimension (after rounding).
  `restoredWindowState` falls back to `defaultSize` for a missing, half-written or non-positive pair.
- Saves wait for `debounceMs` (500) of stillness, so a drag is one write. A fresh window saves its
  default size once it has held still.

## Back from the keyboard and the mouse

```kotlin
val back = remember { BackKeyHandler { backEvents.tryEmit(Unit) } }
Window(onKeyEvent = back::onKeyEvent, /* ... */) {
    back.TrackWindowFocus()
    Box(Modifier.backMouseButton { backEvents.tryEmit(Unit) }) { /* ... */ }
}
```

- Escape and Backspace are Back; no other key is. `onKeyEvent` is the bubble phase, so a focused text
  field consumes Backspace first and editing is unaffected. **Escape is not consumed by a text field
  and still goes back.**
- A press fires once; auto-repeat is ignored until the KeyUp.
- A window that loses focus forgets held keys (`TrackWindowFocus`), because the KeyUp may be delivered
  to another window. Without it the first Back after switching away mid-press is lost.
- `backMouseButton` fires on the rising edge of the mouse side button, once per physical press.
  Desktop only: on Android the platform already sends Back as a key.

## Window focus

`WindowFocus` holds whether a window has focus as a `StateFlow<Boolean>`. It is a plain object, so
create it at app start, before any window, and hand `focused` to services that should only work
while the user is looking:

```kotlin
// App start, alongside the dependency graph:
val windowFocus = WindowFocus()
val poller = StatusPoller(active = windowFocus.focused) // any StateFlow<Boolean> consumer

application {
    Window(onCloseRequest = ::exitApplication) {
        windowFocus.TrackWindowFocus() // feeds it from this window
        val lifecycleOwner = rememberWindowFocusLifecycleOwner(windowFocus)
        // ...
    }
}
```

- `focused` starts `false`, and returns to `false` when the window leaves composition. Use one
  holder per window. `setFocused` sets it by hand (tests, or a non-Compose window).
- `rememberWindowFocusLifecycleOwner(windowFocus)` returns a `LifecycleOwner` driven by the same
  holder: `RESUMED` while focused, `STARTED` while not, and `DESTROYED` when it leaves composition.
  Hand it to the screen lifecycle of the shell. It reads the holder only; `TrackWindowFocus` feeds it.
- `rememberWindowFocusLifecycleOwner()` without arguments does both for an app that needs focus only
  inside Compose.

## Closing the splash

```kotlin
Window(onCloseRequest = ::exitApplication) {
    CloseSplash()
    // ...
}
```

`CloseSplash()` closes the image Java has shown since the process started, once the window's content first
composes. The image comes from `sageDesktopApp.splashImage`; see
[the splash](../../../docs/convention-plugins.md#desktop-splash). Without a splash or a display it does
nothing, and calling it again is safe.

## The window's icon

```kotlin
Window(onCloseRequest = ::exitApplication, icon = rememberWindowIcon("icons/myapp.png")) { /* ... */ }
```

`rememberWindowIcon` loads an image from the classpath: the file above is
`src/main/resources/icons/myapp.png`, and the path has no leading slash. A 256 px PNG is a good size; WebP
works too, SVG doesn't. A resource that is missing or isn't an image gives `null`, and the window then has
the platform's default icon. The icons of the packages are set apart from this, in `nativeDistributions`.

## Opening a link

```kotlin
when (val result = openUrl(url)) {
    OpenUrlResult.Opened -> Unit
    is OpenUrlResult.Rejected, OpenUrlResult.Unsupported, is OpenUrlResult.Failed -> log(result)
}
```

`openUrl` never throws. Only `http` and `https` are opened unless `allowedSchemes` says otherwise;
anything else, a relative path or text that is not a URI is `Rejected`. A machine with no desktop or
browser support is `Unsupported`; an IO, security or platform failure is `Failed`. The platform call
sits behind `UrlBrowser` (AWT's `Desktop` by default), so nothing in the tests opens a browser.

## Tests

All run headless (`java.awt.headless=true`) with no real window: the window state, key handler and
open-link policy are plain unit tests, and so are closing the splash, over a fake of Java's, and decoding
the window's icon, from small fixtures. The text-field, mouse-button, window-focus and focus-lifecycle
cases drive Compose with `runComposeUiTest`. `WindowFocusTest` pins the holder's start state, that
`TrackWindowFocus` follows the window and reports unfocused once it leaves, and that the lifecycle
owner built on a holder follows it.

## Module facts

- **Plugin:** `sage.jvm` + the Compose compiler; opted out of `sage.jvm`'s Android API check (`sageJvm { androidApiCheck = false }`), since
  AWT and Compose Desktop are not on Android
- **Targets:** JVM (desktop) only: every API here is Compose Desktop or AWT
- **Source sets:** `main`, `test`
- **Dependencies:** `:common:storage:common`, Compose UI, AndroidX lifecycle runtime and coroutines (all `api`:
  in public signatures); Compose runtime (`implementation`)

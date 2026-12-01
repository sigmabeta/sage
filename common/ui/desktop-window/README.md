# `:common:ui:desktop-window`

> The window plumbing every Compose Desktop app repeats: a window size that survives restarts, Back
> from the keyboard and the mouse side button, a lifecycle that follows window focus, and opening a
> link in the browser.

Plain JVM; it depends on Compose Desktop, `:common:storage:common` and AndroidX lifecycle, and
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
  parameters because apps differ in them.
- Only a floating, un-minimized window is saved. Maximized, fullscreen and minimized windows report
  the screen's bounds or whatever the platform does, and saving those reopens the next launch as a
  floating window the size of the display.
- A size is never saved or restored if it is zero or less in either dimension (after rounding).
  `restoredWindowState` falls back to `defaultSize` for a missing, half-written or non-positive pair.
- Saves wait for `debounceMs` (500) of stillness, so a drag is one write. A fresh window saves its
  default size once it has held still, as the apps always have.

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
  and still goes back**; that is how the existing apps behave and it is kept.
- A press fires once; auto-repeat is ignored until the KeyUp.
- A window that loses focus forgets held keys (`TrackWindowFocus`), because the KeyUp may be delivered
  to another window. Without it the first Back after switching away mid-press is lost.
- `backMouseButton` fires on the rising edge of the mouse side button, once per physical press.
  Desktop only: on Android the platform already sends Back as a key.

## Window focus lifecycle

`rememberWindowFocusLifecycleOwner()` returns a `LifecycleOwner` that is `RESUMED` while the window
has focus, `STARTED` while it does not, and `DESTROYED` when it leaves composition. Hand it to the
screen lifecycle of the shell.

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
open-link policy are plain unit tests; the text-field, mouse-button and focus-lifecycle cases drive
Compose with `runComposeUiTest`.

## What the existing copies did

| Concern | Copy A (sample app) | Copy B (music app) | Copy C (sheet app) | Shared |
|---|---|---|---|---|
| Size keys / unit | `window.width`/`window.height`, whole dp | same | none | keys are a parameter, default as A/B |
| Default size | 1000x800 | 800x600 | none | parameter |
| Maximized / fullscreen / minimized sizes | not saved | **saved** | n/a | not saved (A) |
| Stored size <= 0 | rejected | **restored as is** | n/a | rejected (A) |
| Held Back keys on focus loss | cleared | **not cleared** | n/a | cleared (A) |
| Escape/Backspace in a text field | Backspace stays with the field; Escape goes back | same | n/a | same |
| Mouse side button | rising edge | rising edge | none | rising edge |
| Open link | any URI, throws on bad one, silent if unsupported | same | same | `http`/`https` default, never throws, returns a result |
| Focus lifecycle owner | RESUMED / STARTED / DESTROYED | none | focus as a flow in the app | A's owner |

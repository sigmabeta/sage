# `:common:ui:keyboard-focus`

> Arrow keys that move focus, for the Compose targets that do not do it themselves, and the keys of a
> page-turning pedal, for any screen.

Compose on desktop and the web wires only Tab and Shift-Tab to focus traversal. Android's D-pad
moves focus natively. `arrowKeyFocus()` gives the other targets the same behaviour. Targets:
Android, JVM and JS, so a browser build uses the same code as the desktop one.

## `Modifier.arrowKeyFocus()`

Apply it once, high in the tree, to the container that holds the UI:

```kotlin
Box(Modifier.fillMaxSize().arrowKeyFocus()) { AppUi() }
```

- It listens in the bubble phase. The focused element sees each key first, and only unconsumed keys reach the
  modifier. SAGE's own text fields keep Left and Right for their caret. An app's state-based `BasicTextField` or
  `TextField` keeps them only until the caret is at the end of the text; `keepLeftAndRightKeys()` in
  `:common:ui:composables` keeps them there too.
- Only key-down is handled. Up, Down, Left and Right move focus in that direction.
- A press that moves focus is consumed. A press at the edge, where focus cannot move, is **not**
  consumed, so it is not swallowed and a lazy list can compose the next row before focus steps onto it.
- `arrowFocusDirection(key)` is the underlying mapping: the direction for an arrow key, `null` for
  every other key.

## `Modifier.pedalKeys(onPress)`

A page-turning pedal is a keyboard that sends PageDown and PageUp, or Right and Left. `pedalKey(key)` is that
mapping: `PedalKey.FORWARD`, `PedalKey.BACK`, or `null` for every other key. Apply `pedalKeys` once, to the
container that holds the whole UI, with a callback only while the pedal has something to do:

```kotlin
Box(Modifier.fillMaxSize().pedalKeys(if (isPlaying) ::onPedal else null)) { AppUi() }
```

- **With a callback** it takes the four keys in the preview phase, before a focused slider, list or button sees
  them, and consumes key-down and key-up. Every other key passes through.
- **Once per press.** The key-downs a held key repeats call nothing. Android says which those are. Compose doesn't
  pass that on elsewhere, so there a key-down is a repeat while the key is down. A key-up that is lost with the
  window's focus is forgotten. A key-up that goes to a menu or dialog in the same window isn't noticed: a press
  within 2 s of the last key-down is then taken for a repeat, and a later one counts.
- **A key held since before** the callback was set doesn't count: always on Android, and elsewhere if something in
  the container had focus when it went down.
- **Focus.** Compose sends a key only along the focused path. While nothing in the container has focus and the
  window has, the container takes it: at the start, when the focused element goes or is disabled, and when the
  window comes back. It never takes focus from an element inside it, draws nothing, opens no on-screen keyboard and
  is no stop for Tab or the arrow keys. It does take focus from an element *outside* it in the same window, so
  it must hold everything that can be focused.
- **Without a callback** (`null`) keys and focus are as they would be without the modifier. If the container had
  focus, it lets go of it as any element does: then nothing has it, except that Android, outside touch mode, focuses
  the first element.
- A dialog or a menu has a focus of its own, so the keys go there while it is open.

A viewer doesn't need it: `:common:ui:page-strip` and `:common:ui:viewer-controls` take these keys themselves, and
Turn again each time a held key repeats.

## Tests

`jvmTest` drives real UIs through `runComposeUiTest`. `ArrowKeyFocusTest` has a column and a row of focusable cells:
stepping, both edges, non-arrow keys and the key table. `PedalKeysTest` has a button, a slider and cells: a press with
nothing focused, after the focused button went or was disabled and after the window came back, held keys, a slider left
unmoved, Tab, and everything as before once it is off. `PedalPressesTest` pins what counts as a press.
`PedalKeysTouchModeDeviceTest` (`androidDeviceTest`) sends the system's own key events to a window in touch mode, where
a button can't have focus. The gate only compiles the device tests; run them on a connected device with
`./gradlew :common:ui:keyboard-focus:connectedAndroidDeviceTest`.

## Module facts

- **Plugin:** `sage.kmp` + `sage.kmp.js` + `sage.compose.kmp` + `sage.compose.uitest`
- **Targets:** Android, JVM; JS when built with `-Psage.js`
- **Source sets:** `commonMain`; `androidMain`, `jvmMain` and `jsMain` say whether a key-down is a repeat; `jvmTest`
  (mirrored to `androidDeviceTest`)
- **Dependencies:** Compose only (from `sage.compose.kmp`); no SAGE module

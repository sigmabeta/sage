# `:common:ui:keyboard-focus`

> Arrow keys that move focus, for the Compose targets that do not do it themselves.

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

## Tests

`jvmTest` drives a real column and row of focusable cells through `runComposeUiTest`: stepping,
both edges, non-arrow keys and the key table.

## Module facts

- **Plugin:** `sage.kmp` + `sage.kmp.js` + `sage.compose.kmp` + `sage.compose.uitest`
- **Targets:** Android, JVM; JS when built with `-Psage.js`
- **Source sets:** `commonMain`; `jvmTest`
- **Dependencies:** Compose only (from `sage.compose.kmp`); no SAGE module

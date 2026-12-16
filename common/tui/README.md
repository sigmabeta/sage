# `:common:tui`

> Building blocks for full-screen terminal apps: immutable list/page/filter state, a key map,
> pure menu/table/status text builders, an ANSI frame painter over Mordant, a shared terminal string
> vocabulary and a picker helper.

A plain-JVM module. App-specific state machines, screens and source adapters stay in the app; this
module holds the parts every terminal app writes the same way.

## Why depend on this module

Depend on `:common:tui` when an app has an interactive terminal UI. It gives the app one list
cursor/paging model, one key table, one frame protocol and one vocabulary for shared terminal
labels, so those pieces cannot drift between apps. One-shot CLI output can use the pure
[TuiScreens] builders without opening a terminal at all.

## Contents

| File | What it is |
| --- | --- |
| `TuiListState.kt` | `TuiListItem` and immutable `TuiListState`: filter, cursor, page window, movements and `onKey`. |
| `TuiKeymap.kt` | `TuiKey` intents and `TuiKeymap.map(rawKey, ctrlC)` from terminal key names to intents. |
| `TuiScreens.kt` | `TuiScreens.menu`, `TuiScreens.table` and `TuiScreens.statusLine`: pure newline-terminated screen text. |
| `TuiPainter.kt` | `TuiPainter(terminal)`: `enter`, `paint`, `leave` and the exact `payload(frame)` byte protocol. |
| `TuiStrings.kt` | `TuiStringId : SageStringId` and `TuiStrings.english`, the shared terminal vocabulary. |
| `TuiPicker.kt` | `TuiPicker` label/result mapping and `Terminal.pick(strings, items, title, label)`. |

## List state and key map

`TuiListState` is a value: every operation returns a new state, so a terminal model can keep it,
diff frames and test key sequences without a terminal.

```kotlin
var list = TuiListState(items = rows, pageSize = 10)
list = list.withFilter(query)      // resets to page 0 and the first selectable match
list = list.onKey(TuiKey.DOWN)     // same as list.moveDown()
val shown = list.visible()         // the current page of the filtered items
val picked = list.selected()       // null when nothing matches or nothing is selectable
```

- `cursor` is an index into `filtered()`, not into the page; turning a page follows the cursor.
- Filtering is case-insensitive substring matching on `label`, `detail` and `id`; a blank filter
  matches everything.
- Movement clamps at the first and last selectable item and skips rows with `selectable = false`.
- `page`, `pageSize` and an out-of-range cursor are clamped when read, so a copied or filtered state
  never renders an empty page while matches exist.
- `TuiKeymap.map` maps terminal key names (`ArrowUp`, `Enter`, `PageUp`, `Home`, `q`, …) and short
  action names (`up`, `enter`, `pgup`, `home`, …) to `TuiKey`; Ctrl-C always maps to `QUIT` and an
  unknown key maps to `null`.

## Screen builders

`TuiScreens.menu` takes a title, intro lines, a list of `Row.Heading`/`Row.Item` and a help line.
The selected index counts selectable items only; an out-of-range cursor draws no marker, a checked
item grows a `[x] ` or `[ ] ` prefix, and a detail follows an em dash. A menu of plain items is the
same output a minimal title/rows/help menu has always produced.

`TuiScreens.table` lays out headers and rows in aligned columns with two-space gaps and no trailing
spaces, measuring widths in UTF-8 bytes so multibyte cells pad identically everywhere. Pass
`selected = -1` for no cursor column; otherwise the selected row's first cell gets `> ` and every
row's first cell gets `  `. `TuiScreens.statusLine` returns one text line newline-terminated.

## Painter

`TuiPainter` owns the byte protocol for a repainting full-screen app:

```kotlin
val painter = TuiPainter(terminal)
painter.enter()                 // alternate screen on, hide cursor
painter.paint(frame)            // false when the frame is unchanged
painter.leave()                 // show cursor, restore the alternate screen
```

`payload(frame)` starts at home, appends erase-to-end-of-line after every line, separates lines with
`\r\n`, and ends with erase-to-end-of-screen, so a shorter line leaves no tail from an older frame.
The payload goes through `rawPrint`, never `print`: bracketed `[...]` text is data, not Mordant
markup. `enter` and `leave` reset the last frame, so re-entering redraws even if the text is the
same.

## Strings and picker

`TuiStringId` implements SAGE's `SageStringId`, and `TuiStrings.english` maps every id to its English
text. Merge it into the app's single provider table:

```kotlin
val strings = MapStringProvider(TuiStrings.english + SageComponentStrings.english + myAppStrings)
```

`TuiStringId` covers shared chrome only: back, cancel, exit, yes/no, key legends, loading and empty
text. App-specific titles and rows belong in the app's own id enum.

`Terminal.pick` is the arrow-key picker over a list, using `interactiveSelectList`, with numbered
rows and a cancel row read from `StringProvider`:

```kotlin
val picked: Item? = terminal.pick(strings, items, title = "Choose one") { it.label }
```

`TuiPicker.labels` and `TuiPicker.resolve` hold the ordinal-prefix and cancel mapping as pure
functions.

## Checks

`./gradlew :common:tui:check`. The tests pin the painter's exact ANSI payload, alternate-screen and
unchanged-frame behaviour and raw markup handling; byte-for-byte menu and table output including
UTF-8 column widths and cursor placement; list filtering, bounds, paging, non-selectable rows and
empty lists; every key-map branch; every string id and its exact English text merged into a
`MapStringProvider`; and picker label/result mapping.

## Module facts

- **Plugin:** `sage.jvm`; opted out of its Android API check (`sageJvm { androidApiCheck = false }`),
  since a terminal app is host-only
- **Targets:** JVM only
- **Source sets:** `main`, `test`
- **Dependencies:** `:common:ui:strings` (`api`: `StringProvider` and `SageStringId` appear in public
  API) and `mordant` (`api`: `Terminal` appears in public API); tests use JUnit 4

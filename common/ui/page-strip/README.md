# `:common:ui:page-strip`

> The rules of a page-strip viewer: where a Turn lands and which Page is the Focused page.

A page-strip viewer shows a Sheet as one horizontal strip of Pages, each sized to fit whole in the
viewport. This module holds the policy for that strip as pure functions, so the rules can be tested
without a UI and a composable only has to animate to their results. It has no Compose dependency.

## Contents

| File | What it is |
| --- | --- |
| `PageStripLayout.kt` | `data class PageStripLayout(pageCount, pageAspect, viewportWidth, viewportHeight, zoom = 1f)`: the strip's geometry (`pageWidth`, `stripWidth`, `isWide`, `fullyVisibleCount`) and queries on it (`pageStart`, `isFullyVisible`, `pageUnderViewportCentre`, `clampOffset`). |
| `PageStripPolicy.kt` | `TurnDirection`, `StripPosition(offset, focusedPage)`, and the policy functions `turn`, `canTurn`, `placePage` and `focusAfterScroll`. |

## Coordinates

- `pageAspect` is a Page's `width / height`. At zoom 1 a Page is `min(viewportWidth, viewportHeight *
  pageAspect)` wide, and Pages sit edge to edge with no gaps.
- Every length and offset is in **zoomed** strip coordinates: Page widths are multiplied by `zoom`,
  and an offset is the zoomed strip x at the viewport's left edge.
- Offsets are clamped to `[0, stripWidth - viewportWidth]`. A strip no wider than the viewport is
  centred, which shows up as the negative offset `-(viewportWidth - stripWidth) / 2`.
- Pages are 0-based.

## Using it

```kotlin
val layout = PageStripLayout(pageCount, pageAspect, viewportWidth, viewportHeight)
var position = placePage(layout, requestedPage)                       // opening
position = turn(layout, position.offset, position.focusedPage, TurnDirection.FORWARD)
val focus = focusAfterScroll(layout, previousOffset, newOffset, position.focusedPage)
position = placePage(resizedLayout, position.focusedPage)             // resize or rotation
```

Enable the Turn controls with `canTurn`, which is true exactly when a Turn would change the offset or
the Focused page.

## Module facts

- **Plugin:** `sage.kmp`
- **Targets:** Android + JVM
- **Source set:** `commonMain`; tests in `commonTest` (run as `jvmTest`)
- **Dependencies:** none

## Tests

`commonTest` pins narrow and wide Turns with odd and even counts of fully visible Pages, clamping at
both ends, short strips and one-Page Sheets, `canTurn` at the ends, focus after a scroll and while
zoomed, and the opening and post-resize positions.

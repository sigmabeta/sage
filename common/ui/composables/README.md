# `:common:ui:composables`

> Shared Compose UI building blocks: `CollageLayout`, `LogView` and the `ListModel` renderer suite.

The home for `@Composable` code that more than one consuming app needs and that isn't a screen
scaffold (those live in `:common:ui:list-screens`). It holds three things:

1. `CollageLayout` — a layout tile for multi-image collages.
2. `LogView` — a growing monospace log that keeps its end in view.
3. The **`ListModel` renderer suite** — the built-in `@Composable` renderers for every
   `net.sigmabeta.sage.components.ListModel` type SAGE ships, dispatched from one entry point
   (`ListModel.Content`) and customisable through one CompositionLocal config
   (`ProvideSageRenderers` / `SageRenderers`).

The `ListModel` data types these renderers draw live, Compose-free, in `:common:ui:components`.
Text comes from the app's `StringProvider` (see below); images load through Coil (this module
depends on Coil and the `:common:ui:icons-real` implementation). A composable that builds its own Coil request
passes the image's address through `platformImageModel` first, as `CrossfadeImage` does, so that a file path with
a `#` or `?` in it still loads.

## Rendering a list

`ListScreen` and `GridScreen` (in `:common:ui:list-screens`) accept an `itemContent`; the renderer
suite supplies it:

```kotlin
import net.sigmabeta.sage.ui.composables.Content

ListScreen(
    state = listState,
    itemContent = { model, sink, debug, modifier, padding ->
        model.Content(sink, debug, modifier, padding)
    },
)
```

`ListModel.Content` is an extension on `ListModel` that first consults
`LocalSageRenderers.current.contentFor(this)` and falls through to the built-in `when` otherwise.
It tags each row with its model type (for UI-test selection) and wraps it in a perf-measurement
section.

## Active rows

Every built-in clickable row model that carries `active` (`SingleTextListModel`,
`LabelValueListModel`, the `NameCaption*`, `IconName*` and `ImageName*` rows, `WideItemListModel`
and `GridImageListModel`) applies `selected` semantics to its clickable root: `true` for the active
row and `false` otherwise, so accessibility services announce the active row. `SearchResultListModel`
has no selection state and sets none.

## Page-shaped images

An `ImageNameCaptionListModel` with `imageShape = RowImageShape.PAGE` shows its image as an upright page instead of a
circle, for an app that lists documents. The default, `CIRCLE`, is the row as it always was.

- The row measures its own width, inside its margins. Under 600 dp the page is 48 × 64 dp in a row of 80 dp; from
  600 dp it is 60 × 80 dp in a row of 96 dp. The height is a minimum: large text makes the row taller, and the page
  keeps its size and stays centred.
- The page is an `ElevatedRoundRect` with 4 dp corners and a 4 dp shadow. In the active row the shadow rises to 8 dp
  and is tinted `primary`; Android before API 28 can't tint a shadow and draws it black.
- An active page's shadow is longer than the 8 dp the row leaves for it, so the row doesn't clip it and it may fall on
  the row below. Give a list its margins as content padding, not as padding around it, or the outermost shadows are cut.
- Supply a 3:4 picture. Any other ratio is cropped to 3:4 around its middle.
- `LoadingType.TEXT_CAPTION_PAGE` is its loading placeholder, at the same height.

The row's semantics and highlight are the round row's.

## Edit rows keep their text

What the user types in an `EditTextListModel` row is not part of the app's state, but it lasts as long
as the app keeps the row in its list: while the row is scrolled out, laid out in another pane, or on
a screen or tab the user left. `KeepEditTextDrafts(items, actionSink) { ... }` does that, and
`ListScreen`, `GridScreen` and `ReorderableScreen` already wrap their rows in it. An app does nothing.

- The text (and cursor) lives in the `actionSink` when that is a `ViewModel`, as SAGE's `ListViewModel`
  is, so two screens that render one view model's rows share it. For any other sink, a lambda around
  the view model say, it lives in the current `ViewModelStoreOwner`, which is one screen's.
- Lists shown at the same time share a row's text, and it stays while any of them has the row open.
- A row that leaves the list starts from `initialText` when it comes back, whatever closed it. A
  state that drops its rows for a moment, to show a loading placeholder say, drops the text too.
- An edit row's `id` must be unique among all the lists of one view model, not only within one list.
  With sinks that are not a `ViewModel` it must be unique across the whole screen: every such list under
  one `ViewModelStoreOwner` shares one set of texts, even when the lists have different sinks.
- Rows inside a `SectionListModel`, `DismissibleListModel` or `DraggableListModel` are found. A row
  inside an app's own container model, or in a list drawn without these screens or this wrapper,
  keeps its text only while it is composed.
- Like the view model, the text does not survive process death.

## Name rows

The `NameCaption*`, `IconName*` and `ImageName*` rows that are one click target are drawn from the internal parts
in `NameRowParts.kt`; build a new row of this kind from them too.

- `NameRow` is the full-width click target with its content inside the list's margins. `nameRowFrame` is the same
  target as a modifier, for a row that lays out its own content.
- `rowTextColor`, `rowValueColor` and `rowFontWeight` are the active look. The colours are `State`s that `TintedText`
  reads while drawing, so their animation recomposes no row.
- `NameOverCaption` is the name above its caption, placed by their baselines; `RowNameText` and `RowCaptionText` are
  its two texts.

**A row with nothing to do takes no input.** When its `clickAction` is `SageAction.Noop`, such a row, a page-shaped
row, a search result, a status card or a summary line has no ripple, focus stop or click semantics. It still reads as
one accessibility node and, when it has an active state, still reports it as selected. `clickTarget` is the one
implementation. Other renderers stay clickable with `Noop`.

## Icon, name and value row

`IconNameValueListItem` renders `IconNameValueListModel`: a 24 dp leading glyph (a SAGE icon, an
app glyph, or an upper-cased initial in a 24 dp rounded square), a 12 dp gap, a one-line name, then
an optional 8 dp-gapped `labelLarge` value text capped at 45% of the row width and/or an 8 dp-gapped
24 dp value icon tinted by its tone and followed by a 4 dp end inset. Without a caption the name is
one line of `bodyMedium` and the row is 52 dp at font scale 1; an empty caption takes exactly that
layout path. With a `caption`, the name and caption use the name/caption row's `titleMedium` over
`bodySmall` styles and baselines in the width between the glyph and the value, one line each and
ellipsised, the row is 58 dp at font scale 1 (76 at 1.3 and 113 at 2.0, the same as
`NameCaptionValueListItem`), and the value keeps its 45% cap while glyph, value and icon are
vertically centred. A captioned row's loading placeholder is `LoadingType.TEXT_CAPTION_IMAGE`, whose
height matches it at those scales. The row fills its column and uses the name rows' shared
focus-area padding and selected semantics (see [Name rows](#name-rows)). Without a value it may sit
in a parent that asks for its intrinsic size, captioned or not; with value text it may not. Active
rows colour the leading registry/app glyph, name, caption and value text `primary` and bold the
name and value; the value icon keeps its tone, and an active initial switches to
`primaryContainer`/`onPrimaryContainer`. With `SageAction.Noop` there is no ripple and no click
semantics. The row merges into one accessibility node holding the name, caption, value text and the
value icon's content description, in that order; the leading glyph is decorative. Tones map
`NEUTRAL` to `onSurfaceVariant` and the other four to `sageStatusColors()` from `:common:ui:theme`,
whose defaults are `error` for `negative`, `outline` for `muted`, and accessible green and amber
for `positive` and `caution`.

## Action row

`ActionItem` renders `CtaListModel`: a 24 dp leading icon tinted `primary`, a 12 dp gap and a one-line
`titleMedium`/`primary` name with 16 dp above and below. An optional 8 dp-gapped value sits at the end
of the row, vertically centred, in the same `labelLarge`/`onTertiaryContainer` style as the other
value rows and capped at 45% of the row's width; the name takes the remaining width and ends in an
ellipsis. Without a value the row is the icon and name alone. The whole row is one click target that
sends `clickAction`, and its merged node reads the name then the value.

## Status card and summary line

`StatusCard` renders `StatusCardListModel`: a card for a sideways row, with a 24 dp leading glyph,
a 12 dp gap, a `titleSmall`/`onSurface` name over a `bodySmall`/`onSurfaceVariant` caption, and an
optional 8 dp-gapped 24 dp toned status icon. It sets its own width from the font scale, 240 dp at
1.0 up to a 320 dp cap at 1.5 and above, unless the cell constrains it; in a grid cell the cell's
width wins. Its height comes from the measured `titleSmall` and `bodySmall` line heights (16 dp
plus two name lines plus one caption line: 72 dp at scale 1.0, 100 at 1.5 and 128 at 2.0), so
one-line, two-line and no-caption cards in a row share a height. It uses `surfaceContainer` fill,
`RoundedCornerShape(style.wideItemCornerRadius)`, `style.cardElevation` shadow and
`style.itemVerticalSpacing` outer vertical padding. The name takes two lines and the caption one,
each ending in an ellipsis; a card without a status icon leaves its space to the text, and an
empty caption centres the name. The whole card is one target: with `SageAction.Noop`
there is no ripple, focus or click semantics; otherwise tap, Enter or Space sends the action with
Button role, and the state layers are clipped to the card shape. The merged accessibility node
reads the name, caption then the status icon's content description; the glyph is decorative, and
the status description is dropped when it equals the caption so the word is spoken once.

`SummaryLine` renders `SummaryLineListModel`: a full-width `labelLarge` line with 8 dp above and
below the text (36 dp at scale 1.0), wrapping without a line limit. A tappable line is `primary`
with Button role, its `clickLabel` as the click action's label, and the standard state layers over
the full-width `FocusAreaShape` area with `outerFocusPadding`/`innerFocusPadding`; Compose extends
its touch area to 48 dp. A plain line (`SageAction.Noop`) is `onSurfaceVariant` with no ripple or
click semantics. It is not a live region.

The leading glyph and status-icon drawing of `IconNameValueListItem` and `StatusCard` lives in one
shared internal file, `RowGlyphDrawing.kt`.

## Image card and label tag

`ImageCard` renders `ImageCardListModel`: the picture fills the cell in its own proportions with 8 dp
corners and a 1 dp `outlineVariant` edge, capped at 560 dp high (then narrower than the cell and
start aligned); below it come an 8 dp-gapped `titleMedium` name (two lines), optional wrapping
labels 4 dp below (24 dp minimum height, 4 dp apart), a 4 dp-gapped four-line `bodyMedium` caption,
and 16 dp below the last line. A whole card shows a tall picture from its top. With `onPanel` the
picture is centred on a `surfaceContainerHighest` panel, 8 dp padded, at least 96 dp high, at most
its real size. The whole card is one button and one accessibility node: it reads the name, labels
then the full caption, and the picture is decorative. The press, hover and focus state layer is
SAGE's indication over a 12 dp rounded rect extending 4 dp past the top and sides and ending 8 dp
below the last line. Loading and failed pictures use `CrossfadeImage`'s placeholder and
`ErrorImage` in the picture's shape. With `pictureCrop` the loaded picture and the cached picture
shown while another loads are clipped to that part and fill the frame with the same crop scale and
alignment; error and placeholder icons and generated preview art stay whole.

`LabelTag(text, tone, modifier)` draws one short tag in a `LabelTone`: `HIGHLIGHT` is
`primaryContainer`/`onPrimaryContainer`, `NOTICE` is `tertiaryContainer`/`onTertiaryContainer`, and
`NEUTRAL` is `surfaceContainerHighest`/`onSurface`. `LabelRow(labels, modifier)` draws several, wrapped; the card uses it,
and an app gives it to the image viewer's panel.
`CrossfadeImage` takes `alignment: Alignment = Alignment.Center`, so existing callers stay centred
and a tall picture can ask for `TopCenter`. It also takes `crop: ImageCrop? = null`: a crop shows
only that part of the loaded or cached picture at the same scale and alignment, and its size
request allows for the smaller part, loading the original when it passes the largest bucket.
Without a crop the request keeps its old bucketing. Error and placeholder icons, generated preview
art, collages and app renderers are not cropped.

## Top bar

`SageTopBar` is a collapsing top bar with a crossfading single-line title, a leading affordance and
an `actions` slot. No Material experimental opt-in is needed to call it: the collapse state is a
`TopBarScroll`, not Material's behaviour type.

```kotlin
val scroll = rememberTopBarScroll()
ReExpandTopBarOnRouteChange(scroll, routeKey = currentRoute)

Scaffold(
    modifier = Modifier.topBarNestedScroll(scroll),
    topBar = {
        SageTopBar(
            title = title,
            scroll = scroll,
            leading = if (canGoBack) {
                TopBarLeading.Back(description = backText, onClick = onBack)
            } else {
                TopBarLeading.Menu(description = menuText, onClick = onMenu)
            },
            centered = false,
            colors = TopBarColors(), // Unspecified keeps Material's defaults
            actions = { /* IconButtons, a picker, ... */ },
        )
    },
) { /* content */ }
```

- **Descriptions are parameters.** Each `TopBarLeading` carries its own accessibility text and an
  optional icon (SAGE's menu and back glyphs by default); `TopBarLeading.None` draws nothing.
- **The title crossfades in place.** Both titles hold the edge the bar keeps still, the start edge
  or (with `centered`) the centre line, and the title slot does not animate its width: it is as
  wide as the widest title still showing, so a longer or shorter title fading in neither slides nor
  is cut off mid-animation.
- **`ReExpandTopBarOnRouteChange`** brings a collapsed bar back on first composition and whenever
  the key changes (tab switch, push, pop). The first run is deliberate: the bar's state is saved, so
  after a configuration change it comes back collapsed and expands again. A recomposition with the
  same key does nothing. The animation is the scroll behaviour's own snap spec, stretched by
  `LocalAnimationScale`: a spring keeps its damping and threshold and takes stiffness over scale
  squared, a tween's duration and delay are multiplied, and at scale 0 (or with no snap spec) the bar
  snaps. A change mid-animation continues from the bar's current height. With `reExpand = false` a
  route change leaves a resting bar where it is, and an expansion still running completes. A caller that expands
  imperatively (for example from a ViewModel) can use `TopBarScroll.snapToExpanded()` or
  `animateToExpanded(scale)`.
- `visible` shows or hides the bar with a vertical expand/fade; `centered` picks the centre-aligned
  Material bar; `SageTopBar(titleContent = ...)` lets the caller draw a richer title.

The module's UI tests run on the JVM and (mirrored) on device: `./gradlew :common:ui:composables:jvmTest`.

## Customising the renderers

Install both locals at once with `ProvideSageRenderers`:

```kotlin
ProvideSageRenderers(
    stringProvider = myStringProvider,
    renderers = SageRenderers(
        style = SageRendererStyle(
            gridCellCornerRadius = 12.dp,
            heroCornerRadius = 20.dp,
        ),
        contentFor = { model -> /* ... */ null },
        previewImage = { sourceInfo, modifier -> /* ... */ },
    ),
) {
    App()
}
```

### `SageRenderers.style`

The `Dp` tokens (`SageRendererStyle`) reproduce the renderers' historical pixels by default and
can be tuned per app: `gridCellCornerRadius` (grid cells), `wideItemCornerRadius` (wide-item
thumbnail and shared-transition clip), `heroCornerRadius` (the destination's hero), and
`itemVerticalSpacing` / `cardElevation` (row rhythm and shadow). `heroMaxHeight` (default `null`, no
cap) limits how tall the hero and its loading placeholder get; a capped hero keeps its ratio and is
centered.

### `SageRenderers.contentFor`

`(ListModel) -> ListModelContent?`, consulted **before** the built-ins. Return `null` to fall
through; return a composable to render that model. Use it both for app-owned `ListModel`
subclasses and to replace a built-in renderer. An app row still gets the model-type test tag (on
the `modifier` it is handed) and the perf measurement, exactly like a built-in row, so don't
re-apply the tag yourself. The same `modifier` carries the debug overlay when it is on.

```kotlin
// An app-owned row, dispatched through the same entry point.
val renderers = SageRenderers(
    contentFor = { model ->
        when (model) {
            is MyFeatureRowModel -> { _, sink, _, modifier, padding ->
                MyFeatureRow(model, sink, modifier, padding)
            }
            else -> null // fall through to the built-ins
        }
    },
)

// Overriding a built-in renderer.
val overridden = SageRenderers(
    contentFor = { model ->
        if (model is WideItemListModel) {
            { m, sink, _, modifier, padding -> MyWideItem(m, sink, modifier, padding) }
        } else null
    },
)
```

### `SageRenderers.previewImage`

Inspection-mode stand-in art. When `null` (default) `FakeImage` — reached from `CrossfadeImage`
under `LocalInspectionMode` — draws a deterministic gradient seeded by the source; an app can plug
its own generated art back in through this hook.

### `SageRenderers.imageContentFor`

`(SourceInfo) -> SageImageContent?`, consulted by `CrossfadeImage` for any source it would otherwise
load through Coil. Return `null` to fall through; return a composable to draw that image yourself,
for a source type that needs more than a plain cropped bitmap. `PlaceHolderImage` and `ErrorImage`
are public so app drawing can share the suite's loading and error states; both fill the frame with
their background and centre the whole icon in it, whatever the frame's shape. Preview renders
(`previewImage`) win over it, and `ImageCollage` sources are handled by SAGE, one tile at a time.

A renderer returned here is the one that labels the image. `CrossfadeImage` puts the
`contentDescription` and its image role on its container for every source SAGE draws itself, but not
for a source this hook claims: the app composable receives the description and must apply it in
every state it draws, its own loading and error states included. Passing it to `PlaceHolderImage` and
`ErrorImage` is enough for those two; a custom empty state needs its own `Modifier.semantics`.

```kotlin
val renderers = SageRenderers(
    imageContentFor = { source ->
        if (source.info is PdfConfigById) {
            { info, placeholder, description, modifier -> MyPdfImage(info, placeholder, description, modifier) }
        } else {
            null
        }
    },
)
```

### `SageRenderers.appGlyphFor`

`(String) -> ImageVector?`, consulted by `IconNameValueListItem` and `StatusCard` for a
`RowGlyph.App(key)` leading glyph. Return the app's bundled monochrome vector for the key, or `null`
to fall through to an initial made from the key's first letter. The glyph is drawn 24 dp and tinted
like a SAGE icon, with no content description of its own. `ComponentLibraryHost` copies this hook
along with the other fields.

### `SageRenderers.showListItemDebugOverlay`

Enables the list-item debug overlay on built-in and app-rendered rows. Defaults to `false`, which
paints nothing and leaves the renderers pixel-identical to their default look, with no layout,
semantics or golden changes.

When `true`, each built-in list-item renderer draws over its full bounds a translucent tint (25%
alpha) in a colour unique to that renderer type, a solid full-opacity border in the same colour just
inside the bounds, and the renderer composable's name in small grey text at the bottom centre. The
overlay is draw-only: it does not change layout or size. Nested items (for example inside
`Subsection` or `SectionListItem`) each draw their own overlay.

A row drawn by `contentFor` gets the same overlay, named after its model type, with a stable colour
derived from that name. It rides on the `modifier` the app renderer is handed, so a renderer needs
no overlay code: it only has to apply that `modifier` to its root, as it already does for the test
tag. A renderer that passes the `modifier` on to a built-in row still draws one overlay, the one
named after the model.

## Screen transitions

`Transitions.kt` holds the two screen transitions every SAGE app repeats, each as a pure spec plus a
thin `ContentTransform` builder. Both take the animation scale as a plain argument (pass
`LocalAnimationScale.current`), so they can be tested without a composition.

```kotlin
val scale = LocalAnimationScale.current

// Push / pop inside a tab: a spring slide plus a fade in and a fade out.
AnimatedContent(targetState, transitionSpec = { screenTransition(ScreenDirection.PUSH, scale) }) { ... }

// Switching top-level tabs: the new tab slides in, the old one slides down and fades out.
val density = LocalDensity.current
AnimatedContent(tab, transitionSpec = {
    tabSwitchTransition(tabSwitchSpec(scale), density)
}) { ... }
```

| Constant | Value | Where it is a parameter |
| --- | --- | --- |
| Fade in / fade out | 220 / 140 ms | `baseFadeInMillis`, `baseFadeOutMillis` |
| Slide spring stiffness | `Spring.StiffnessMediumLow` | `baseStiffness` |
| Tab switch duration | 210 ms | `baseMillis` |
| Tab exit slide cap | 400 dp | `maxExitSlide` |

Durations multiply by the scale. A spring has no duration, so its stiffness divides by the scale
squared, which stretches its period by the same factor. A scale of zero or less runs as fast as
possible: durations floor at 1 ms, and the spring's scale floors at 0.01 so nothing divides by zero.
A push enters from the end and a pop from the start. A tab switch always enters from the start.

## Strings

The renderers read accessibility labels from `LocalSageStringProvider` (a
`staticCompositionLocalOf<StringProvider>` that errors when absent). The `.text()` / `.text(arg)`
/ `.textInt(arg)` / `.text(first, second)` helpers are on `SageStringId`, so an app's own ids work
with them too.

To build a provider's table from Compose Multiplatform resources, use `:common:ui:string-resources`
(`loadStringTable` at startup or `rememberStringProvider` in composition), which keys resources by
the lowercased enum name; install the result with `ProvideSageRenderers`.

An app's `StringProvider` must map these eight `SageComponentStringId`s:

| Id | English |
| --- | --- |
| `ACCY_OCL_CHECKBOX` | Toggle checkbox |
| `ACCY_OCL_DROPDOWN` | Expand dropdown |
| `ACCY_OCL_RATING` | Rate |
| `ACCY_OCL_SINGLE_LINE` | Open %1$s |
| `ACCY_OCL_VALUE` | Open |
| `ACCY_ST_DESC_CHECKED` | Checked |
| `ACCY_ST_DESC_LOADING` | Loading |
| `ACCY_ST_DESC_UNCHECKED` | Unchecked |

## Setting controls

`SliderListItem` and `StepperListItem` render `SliderListModel` and `StepperListModel`. Both put
the setting name in the standard labelled-row style at the same left edge as a dropdown or
label/value row, and take their accessibility strings (the slider's content description and each
step button's content description) as plain `String`s from the model, so no new
`SageComponentStringId` is needed. The slider row draws an optional value text and optional
`StepControl` buttons around it in the label line, then a full-width Material 3 slider; the
stepper row puts the value text between its two required `StepControl` buttons and gives the value
a minimum width so it does not jitter as the digits change. Neither row is clickable: only the
slider and enabled step buttons send actions to the `ActionSink`.

## Level Bar

`LevelBarListItem` renders `LevelBarListModel` from the built-in dispatch in
`ListModel.Content`. The row shows an optional title, a bar with one to three overlapping Levels
in declared priority order, start and end labels, and a legend of the Levels. Each legend item
toggles its Level: a shown item has a filled swatch, and a hidden item has a hollow swatch with
quieter text. Hidden Levels count towards neither Excess nor the scale, while every visible Level
keeps its declared colour. Excess past a visible lower-priority Level or the end value continues
in diagonal stripes of the Level's colour, and a value past the end extends the bar with a
divider and a moved end label.

The app supplies the model: the Levels and their display texts and values, the start and end
values and labels, and the optional title and spoken bar description. Use the row-owned mode
(leave `hiddenLevelIds` and `onToggleLevel` null) when the choice belongs to the row: the row
starts with every Level shown, keeps its hidden ids across lazy-list disposal and saved-state
restore, and resets when the screen leaves. Use the ViewModel-owned mode (supply both
`hiddenLevelIds` and `onToggleLevel`) when the screen's state must own the choice: a tap only
sends the action, nothing changes until a new model arrives, and switching back to row-owned
starts with every Level shown. The row forgets its own hidden ids when it is composed as
ViewModel-owned, so it cannot when it is out of view for that whole time. A row-owned hidden id survives its Level leaving the model and
coming back.

The row itself has no click action, ripple or focus. Each legend item is a toggleable switch
with the Level's label and value in its one node, at least 48 dp in each direction, toggled by
a tap, Space or Enter. The bar's drawing and labels share one semantics node whose description
is `barDescription` if supplied, then the start label, then the end label, separated by commas.
The app supplies each of them as a complete label, not as a fragment of a sentence, so the row only
lists them. `barDescription` comes before the two labels and does not replace them. The drawing and label composables carry no semantics of their own, so a hidden start label is
still announced. Right-to-left mirrors the bar drawing, including stripe direction, puts the
start label on the right, and runs the legend from right to left.

The row first appears in its final state, also when it scrolls back into view or is restored with
hidden Levels. Later changes to values, visible Levels, Excess, scale and end label position
animate, and changed texts crossfade, all at `LocalAnimationScale`. A hidden Level shrinks to the
start and a shown one grows from it, at full opacity; its effect on other Levels (stripes, tint
and direction) fades in place at its value. An interrupted change goes on from where it is.
Animated values belong to a Level's id, so keep ids stable when the Levels change; a new
`levelBarId` is a new bar and does not animate. The values are read only while drawing and
placing, so motion does not recompose the row.

The geometry (scale, crossings, parts, stripe direction and tint), the frame drawn for a set of
animated values, and the end position and label placement are pure functions beside the renderer
(`LevelBarGeometry.kt`, `LevelBarFrame.kt`, `LevelBarLabelPlacement.kt`) with JVM tests. One set of
rules in `LevelBarGeometry.kt` works out Excess for settled and moving frames. `LevelBarMotion.kt`
holds the animated values, and `LevelBarDrawing.kt` draws a frame.

## Form rows

`TextFieldListItem`, `ButtonListItem`, `FormMessageListItem` and `CodeBlockListItem` render
`TextFieldListModel`, `ButtonListModel`, `FormMessageListModel` and `CodeBlockListModel` from the
built-in dispatch in `ListModel.Content`. All four use the shared `FORM_ROW_VERTICAL_PADDING`
(8 dp) above and below, read colours and type only from `MaterialTheme`, and are not clickable as
rows.

- **Text field.** A full-width Material 3 `OutlinedTextField` with a floating label. The renderer
  holds the typed text locally and sends `SageAction.TextFieldChanged(id, text)` only when the
  text itself changed; `text` seeds it and a new `resetKey` replaces it with the cursor at the end.
  The IME action is Next (moves focus down) or Done (`SageAction.TextFieldDone(id)`) when
  `submitOnDone` is true; a masked field draws bullets and asks for a password keyboard. A blank
  `placeholder` or `supportingText` passes no slot to the field at all, so a field at its defaults
  keeps the exact height it had before those parameters existed. `isError` colours the field and
  its supporting text through Material's defaults and marks the field invalid; error supporting
  text is a polite live region, while normal supporting text is not.
- **Button.** A full-width Material 3 `Button` (`PRIMARY`) or `OutlinedButton` (`SECONDARY`). An
  enabled click sends `clickAction`; a disabled button sends nothing. `dataId` is the caller's
  stable id, not derived from the label. With `rows` above 1 the button is exactly as tall as that
  many one-row buttons below each other, the padding and touch target between them included; all of
  it is clickable and the label stays centred.
- **Message.** One run of text wrapping without a line limit: `INFO` is `bodyMedium` in
  `onSurfaceVariant`, `HEADING` is `titleMedium` in `onSurface` with heading semantics, and
  `ERROR` is `bodyMedium` in `error` and a polite live region. No icon, background or border.
- **Code block.** `bodyMedium` size and line height in `FontFamily.Monospace`, `onSurface`, on a
  `surfaceContainer` block with 12 dp corners and 16 dp horizontal / 12 dp vertical padding. An
  optional label sits 4 dp above it in `labelMedium`/`onSurfaceVariant`. The text is one
  `SelectionContainer` run: it keeps its line breaks, wraps anywhere and never truncates or
  scrolls sideways.

## Log view

`LogView(text, modifier, contentDescription)` shows a growing monospace log in a
`surfaceContainerLow` block with 12 dp corners and 12 dp padding, filling the height it is given.
The text is `bodySmall` size and line height in `FontFamily.Monospace` (`onSurface`), selectable
through a `SelectionContainer` and wrapping anywhere. It scrolls vertically and keeps its end in
view as `text` grows. An empty log still draws the block, so a pane does not jump when output
starts.

The view is not a live region: a build log would never stop announcing. The caller's
`contentDescription` names it for accessibility; a `null` or blank description adds no label.
The composable is app-agnostic and holds no log state of its own.

## Name/caption/value rows

`NameCaptionValueListItem` renders `NameCaptionValueListModel` from the built-in dispatch in
`ListModel.Content`. It has a `titleMedium` name 4 dp above a `bodySmall` caption, filling the width
the trailing side leaves free, 8 dp before an end-aligned `labelLarge`/`onTertiaryContainer` value.
The value is capped at 45% of the row's width, so a long one ends in an ellipsis instead of crowding
the name, and both sides are vertically centred.

### `NameCaptionValueListItem`

The whole row is one click target that sends `clickAction`, with the focus-area padding and
`selected` semantics of the other clickable rows. The name and caption stay on one line each. The
value wraps to at most two lines; a short value keeps its natural width on one line. An active row
colours its text `primary` and bolds the name and value.

## Shared elements and the artwork handoff

The image renderers animate one screen's artwork into the next. Four locals drive it, and they stay
per-host/per-screen — an app provides them, they are not part of `SageRenderers`:

- `LocalSharedTransitionScope` (`SharedTransitionScope?`) — the app's one
  `SharedTransitionLayout`, above every tab's navigator.
- `LocalScreenTransitionScope` (`AnimatedVisibilityScope?`) — the active screen's transition slot.
- `LocalArtworkHandoff` (`ArtworkHandoff?`) — the row a destination was opened from (its image
  request and corner), so the destination can draw that bitmap on its first frame.
- `LocalAnimationScale` (`Float`) — the animation-speed multiplier; renderers scale their durations
  by it.

## Reduced motion

`isMotionReduced()` is true when `LocalAnimationScale` is 0, the system's animations are off, or the browser asks with
`prefers-reduced-motion`. An animation that ends is over at once in the first two cases anyway. Use it to replace one
that never ends, such as a progress ring, and to leave an animation out in a browser.

Outside a composition, `prefersReducedMotion()` answers for the browser alone. It is false on Android and the desktop.

## Platform behaviour

- **Trace sections** — `TraceSection(label) { ... }` wraps each renderer. The Android actual
  delegates to `androidx.tracing.Trace` (Perfetto/systrace); the JVM and JS actuals are no-ops.
- **Crossfade off on JS** — `crossfadeImagesEnabled` is `true` on Android/JVM and `false` on JS,
  where Kotlin/JS's emulated `Long` ops make the per-cell animation slot-table overhead too costly
  during grid scroll.
- **Per-cell offscreen layer** — `gridCellOffscreenLayerEnabled` is on for Skiko (JVM + JS) and off
  for Android, whose hardware renderer already caches each cell's `RenderNode`.

## Row placement in a lazy list

`animatedRowModifier(state, key)` is the modifier to give each row of a lazy list, grid or staggered
grid in place of `Modifier.animateItem()`. SAGE's list, grid and search screens and
`HorizontalScroller` use it. A caller that needs to know where a `HorizontalScroller` is passes its own `listState`.

```kotlin
LazyColumn(state = listState) {
    items(rows, key = { it.dataId }) { row ->
        row.Content(sink, debug, animatedRowModifier(listState, row.dataId), padding)
    }
}
```

Compose keeps a focused row composed after it leaves the viewport, and a plain `animateItem()` slides
it across the rows in view. This modifier has `animateItem()`'s default animations, but no placement
animation while the layout scrolls or while a focused row is out of view. Rows fade in and out either
way. When `LocalAnimationScale` is 0 or the browser asks for less motion, rows come, move and go in one step. A row recomposes for this when a scroll starts and stops, not on the frames in between.

## Pressing a row that an edge cuts off

Compose gives a pressed row the focus and then scrolls the whole row into view, so the list moves while the
row's page opens. Two modifiers keep it still, sideways too for a card in a `HorizontalScroller`:
`watchPresses()` on the lazy list, grid or row, and `staysWhenPressed()` on each of its rows.
`animatedRowModifier` includes the second, so a list that uses it only needs the first. SAGE's list, grid,
reorderable and search screens and `HorizontalScroller` have both.

The row still gets the focus. Only the request that the press itself makes is held back: Tab, arrow keys, a
D-pad, a screen reader and a program that requests the focus still scroll, and so does a pressed text field.

A row whose content scrolls by itself, such as a line of chips, needs `staysWhenPressed()` inside that scroller as
well. Every scroller passes the request on to the list around it only later, when it can no longer be told from
one that a key made:

```kotlin
Row(modifier.horizontalScroll(rememberScrollState()).staysWhenPressed()) { chips.forEach { Chip(it) } }
```

In a `LazyRow` or a pager it goes on each item or page. `HorizontalScroller` already has it. One `watchPresses()`
on the outermost list is enough.

## Keeping a lazy row at its start

`KeepStartOnPrepend(state, keys)` keeps a non-paginated lazy list, grid or row that is scrolled
exactly to its start (first item at index 0, offset 0) at the start when items are prepended or a
reorder moves the old first item further along. The new items show in the first slot and the
existing ones move along; scrolled at all, the visible items stay where they are. `PrependLazyState`
and `asPrependState()` adapt the list, grid and staggered-grid scroll states, so one effect drives
`ListScreen`, `GridScreen` and `HorizontalScroller`. Pass the item ids remembered from the list, as
those callers do, so an unchanged list costs nothing on recomposition. `isPrepend(previous,
current)` is the pure key rule.

## Sideways row arrows

`HorizontalScroller` shows round previous and next buttons over its edges while a mouse is over the
row. They are built in, so every home row, detail-screen row and loading row gets them with no new
model field, parameter, string or icon. The buttons are mouse-only: touch and pen drag the row as
before, and any touch or pen contact fades the buttons out until the next mouse movement over the
row. The check is the pointer event's type, not the platform.

- Each button is a 40 dp `inverseSurface` circle with a 6 dp shadow and a 24 dp `inverseOnSurface`
  `Icon.Caret` turned a quarter turn to point along the row (mirrored in right-to-left). It sits
  8 dp in from the row's own edge, vertically centred, and shrinks to the row's height when the row
  is shorter than 40 dp. Hovering and pressing use the theme's `inverseOnSurface` state layers, and a
  disabled button draws its icon at 38% opacity.
- The buttons only draw. The row's parent watches the pointer's initial pass and consumes just a primary
  mouse press inside a button's circle, and that press's release, so the card under it is not clicked.
  Touch, pen, both wheel directions and secondary clicks reach the row and its cards as if the button were
  not there, and so does a click in the corners outside the circle. A press that leaves the circle before
  its release does nothing, and neither does one a parent has already consumed or whose release never
  arrives. The mouse is over the row only while its position is inside it, so a drag that ends elsewhere
  leaves no buttons behind.
- A button is shown exactly when the row can scroll that way while the mouse is over the row, so it
  follows the wheel, keyboard, resize and changes to the cards. Buttons fade by opacity only, in
  over `BASE_FADE_IN_MILLIS` and out over `BASE_FADE_OUT_MILLIS`, scaled by `LocalAnimationScale`;
  nothing is composed when a button is neither showing nor fading, so a row at rest draws what it
  did before. A button the pointer is on stays disabled and swallows clicks when a click reaches the
  row's end, until the pointer leaves it; a button fading out for any other reason takes no clicks.
- The row's clear area is its width less 56 dp at each end (8 dp inset, 40 dp button, 8 dp gap).
  Distances are measured from the row's own edge, not from the first card.
  **Next** moves the first card that reaches past the clear area's far end to the clear area's
  start; **Previous** moves the last card that begins before the clear area's start so it ends at
  the clear area's far end. Both use only laid-out cards, so mixed widths work. A card about as wide
  as the clear area (or wider) falls through to its neighbour in that direction; when no neighbour
  is laid out the step is the clear area's width, or half the row's width if the clear area is
  narrower. Motion is one non-bouncy `Spring.StiffnessMediumLow` spring, stretched with
  `scaledStiffness` and `LocalAnimationScale`; each click starts again from what is on screen, and
  the wheel, a drag or a key press takes over during the motion.
- The buttons are not focus stops, clicking one does not move focus, and they are hidden from
  accessibility services: they are pointer-only and duplicate the row's own scroll action. They add
  no accessible semantics, strings or focus stops to any app. This is the deliberate exception recorded in
  `docs/ui-guidelines.md`.
- `RowArrowDistance.kt` holds the pure distance rule with JVM tests, `RowArrowPointer.kt` the hit test,
  mouse tracking and clicks, and `RowArrowButton.kt` the internal button. `HorizontalScroller`'s
  outer parent owns the caller's `modifier` (placement animation, test tag and debug overlay); the scroll
  action stays on the inner `LazyRow`.

## Showing a snackbar

```kotlin
scope.launch { snackbarHostState.showSageSnackbar(event) }
```

A click sends the event's `clickAction` to its `actionSink`. A dismissal sends
`SageAction.SnackbarDismissed(clickAction)`, which a screen may ignore. An event with no
`actionDetails` has no sink, so nothing is sent. Cancelling the launching scope removes the
snackbar and sends nothing.

The duration policy is `snackbarDurationFor(event)`: a plain message is `SnackbarDuration.Short`,
and a message with an action button is `SnackbarDuration.Indefinite`, so the user has time to act
on it. Pass an explicit `duration` to override the policy for one call:
`showSageSnackbar(event, SnackbarDuration.Long)`.

## Swipe to remove

`SwipeToRemoveBox(onRemove, modifier, backgroundColor, content)` lets a right-to-left swipe remove a
row, revealing an error-tinted panel behind it. `onRemove` is called once, after the row settles
swiped away (so a UI test must advance the clock or wait for idle), and not again if the row is
rebuilt from saved state before its owner has removed it. A row that returns to the list, through an
Undo say, is in place and can be swiped away again. If the owner still has the row one second after
`onRemove`, because the Undo was quicker than the list or the removal failed, the row slides back. While
swiping, the row paints `backgroundColor` (default: the theme surface) so the reveal only shows in
the gap; pass the colour the row normally sits on if it is not the surface. Key the rows of a
lazy list by id so a removed row's swipe state is not handed to the row that takes its place.

## Contents

| File | What it is |
| --- | --- |
| `CollageLayout.kt` | `CollageLayout(tileCount, modifier, spacing, tile)` — tiles 1–4 slots into one image. Pairs with `ImageCollage` in `:common:images`. |
| `LogView.kt` | `LogView(text, modifier, contentDescription)` — a growing selectable monospace log that follows its end (see above). |
| `ComposableMapping.kt` | `ListModel.Content` — the built-in renderer dispatch. |
| `SageRenderers.kt` | `SageRenderers` / `SageRendererStyle` / `ListModelContent` and the `ProvideSageRenderers` local. |
| `ListItemDebugOverlay.kt` | The draw-only list-item debug overlay and per-type colour registry behind `SageRenderers.showListItemDebugOverlay` (see above). |
| `LocalSageStringProvider.kt` | `LocalSageStringProvider` and the `SageStringId.text*()` helpers. |
| `ShowSageSnackbar.kt` | `SnackbarHostState.showSageSnackbar(event[, duration])`, `snackbarDurationFor(event)` — shows a `SageEvent.ShowSnackbar` with the duration policy, or an explicit override, and reports to its sink (see above). |
| `Transitions.kt` | Push/pop and tab-switch transition specs and builders, scaled by the animation scale. |
| `SageTopBar.kt`, `TopBarScroll.kt` | The top bar and its collapse state: `rememberTopBarScroll`, `topBarNestedScroll`, `holdTopBar` (content on its way out, whose scrolling must not move the bar), `ReExpandTopBarOnRouteChange`. |
| `SteadyBarInsets.kt` | `steadyBarInsets()`: the insets of the system's bars and the cutouts, the same whether the bars are shown or hidden. For an app's own bars, which then keep their size. |
| `PressedRow.kt` | `watchPresses()` and `staysWhenPressed()`, which keep a list still when a row is pressed (see above). |
| `RowPlacement.kt` | `animatedRowModifier(state, key)` for the rows of a lazy list, grid or staggered grid (see above). |
| `KeepStartOnPrepend.kt`, `PrependLazyState.kt` | `KeepStartOnPrepend(state, keys)` and `isPrepend`; the `PrependLazyState` seam and its list, grid and staggered-grid adapters (see above). |
| `RowArrowButton.kt`, `RowArrowPointer.kt`, `RowArrowDistance.kt` | The row arrow button's drawing, its mouse handling and the pure click-distance rule behind `HorizontalScroller`'s overlay (see above). |
| `SwipeToRemoveBox.kt` | `SwipeToRemoveBox(onRemove, modifier, backgroundColor, content)` (see above). |
| `DismissibleListModel.kt`, `DraggableListModel.kt`, `DraggableListItem.kt` | Row models an app can swipe away or drag, and the drag-handle row. |
| `*ListItem.kt`, `*Item.kt`, `*Image.kt`, `SectionHeader.kt`, `Subsection*.kt`, `LoadingSectionHeader.kt`, `HorizontalScroller.kt`, `EmptyListIndicator.kt`, `SmallText.kt` | One renderer per built-in `ListModel`; `ListModel.Content` dispatches to them. |
| `NameRowParts.kt` | The internal frame, active look, texts and no-action rule the name rows share (see above). |
| `IconNameValueListItem.kt` | The one-line row: leading glyph, name, optional caption, optional trailing value text and toned value icon (see above). |
| `ActionItem.kt` | The clickable CTA row: leading icon, name and optional trailing value (see above). |
| `RowGlyphDrawing.kt` | Shared internal drawing for a 24 dp leading `RowGlyph` and toned `ValueIcon`, used by `IconNameValueListItem` and `StatusCard`. |
| `StatusCard.kt`, `SummaryLine.kt` | The sideways-row status card and the wrapping summary line (see above). |
| `ImageCard.kt`, `LabelTag.kt` | The whole-picture image card and its toned label tag (see above). |
| `SliderListItem.kt`, `StepperListItem.kt` | Numeric setting rows: a label line above a full-width slider, and a single-row stepper. Only the slider and the enabled step buttons take input; the row itself is not clickable, and the label line uses the same padding handling as the other labelled rows. |
| `PageRow.kt` | The page-shaped `ImageNameCaptionListItem` and its loading placeholder, in one shared layout (see above). |
| `LevelBarListItem.kt`, `LevelBarGeometry.kt`, `LevelBarFrame.kt`, `LevelBarMotion.kt`, `LevelBarLabelPlacement.kt`, `LevelBarDrawing.kt` | The Level Bar row (see above); the pure geometry of its Levels (scale, crossings, solid and striped parts, stripe direction and tint); the pure animation targets, frames and stripe phase; the animated values themselves; the pure end position, label placement and collision rule; and the drawing of one frame. |
| `TextFieldListItem.kt`, `ButtonListItem.kt`, `FormMessageListItem.kt`, `CodeBlockListItem.kt` | Shared form rows: a labelled text field with optional placeholder, supporting text and error state; a full-width filled or outlined button; an info, heading or error message; and a selectable monospace code block with an optional label (see above). |
| `NameCaptionValueListItem.kt` | The clickable name/caption/value row (see above). |
| `NameCaptionValueLayout.kt`, `RowMetrics.kt` | The internal layout that row uses, and the sizes, paddings and value width cap the renderers have in common. |
| `CrossfadeText.kt`, `StackFrameSummary.kt` | Text that crossfades when it changes: with Compose's own animation by default, or with SAGE's shared fades and size spring when given an `animationScale`, which also keeps the outgoing text out of semantics. Also the one-line summary of a stack frame. |
| `ReducedMotion.kt` | `isMotionReduced()` and `prefersReducedMotion()` (see above). |
| `SharedElements.kt`, `ImageLabelChoreography.kt`, `AnimationScale.kt` | Shared-element / label-choreography plumbing; the animation-scale local and the duration and spring scaling. |
| `subs/` | Shared primitives: `CrossfadeImage`, `ElevatedRoundRect` and `ElevatedCircle` (a shadow whose height and color can be set), `MenuActionIcon`, `FakeImage`, `TraceSection`, `LocalFirstContentReporter`, `LocalForceFakeImages`, and the platform `expect`/`actual` gates. |
| `utils/` | `FocusAreaShape`, `ImageSize`, small layout helpers, and `keepLeftAndRightKeys()`, which keeps the arrow keys in a text field at the ends of its text. |
| `previews/` | Constants the renderers share with their Android `@Preview` fixtures. |

## Using `CollageLayout`

Data code builds an image source with `SourceInfo.ofUrls(urls)` (none / single image /
`ImageCollage`). Every built-in renderer draws a collage through `CrossfadeImage`; an app's own image
composable branches on the collage case:

```kotlin
val info = sourceInfo.info
if (info is ImageCollage) {
    CollageLayout(tileCount = info.sources.size, modifier = modifier) { index, tileModifier ->
        MyImage(SourceInfo(info.sources[index]), tileModifier)
    }
}
```

## Module facts

- **Plugin:** `sage.kmp` + `sage.kmp.js` + `sage.compose.kmp` + `sage.compose.uitest` (tests)
- **Targets:** Android + JVM; JS when built with `-Psage.js`
- **Source sets:** `commonMain`, `jvmSharedMain` (`src/main/java`), `androidMain`, `jvmMain`,
  `jsMain`
- **SAGE dependencies:** `:common:images`, `:common:ui:components`, `:common:ui:strings`,
  `:common:appcomm`, `:common:ui:icons-real`, `:common:ui:perf-compose`, `:common:ui:theme`
  (status colours for the `IconNameValue` value icon), `:common:web-shell` on JS; tests also use `:testing:uitest-harness`
- **Tests:** `src/jvmTest` runs on the JVM and, mirrored by `sage.compose.uitest`, on a device;
  `CrossfadeImageSemanticsTest` runs through `runSageUiTest` from `:testing:uitest-harness`.
  `HorizontalScrollerKeepStartTest` drives `HorizontalScroller` through prepends and reorders at
  the start, scrolled away, partway into the first card and right-to-left; `HorizontalScrollerPinnedTileTest`
  checks a focused tile stays off-screen while the row scrolls; `HorizontalScrollerRowArrowsUiTest`
  covers the row arrows' show rules, end hold, fading, right-to-left and unchanged layout,
  `HorizontalScrollerArrowStepUiTest` where each click leaves the cards, what interrupts a step and that
  scrolling recomposes nothing, `HorizontalScrollerArrowPointerUiTest` which input the buttons take and
  which they leave to the row, `RowArrowMissedReleaseTest` (desktop only, in `src/jvmTest/desktopOnly`) a
  press whose release never arrives, and `RowArrowDistanceTest` and `RowArrowButtonUiTest` the pure distance
  rule and the button's look.
- **Screenshots:** `:common:ui:composables:screenshot` has the goldens of the page rows and the checkbox row's captions
- **Related:** `:common:ui:string-resources` loads a provider table from Compose resources

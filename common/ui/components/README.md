# `:common:ui:components`

> The shared `ListModel` vocabulary — renderer-agnostic UI item descriptions.

The catalogue of `ListModel` data types that screens emit and the appui layer renders.
Each model is a plain, immutable description of one list row/cell (text, image, CTA,
section, settings control, …) carrying a stable `dataId`, a `columns` span, and its
click/edit `SageAction`s. These are **data types, not Composables** — this module holds
no `@Composable` code (it doesn't even apply the Compose plugin); the actual rendering
lives in the consuming UI layer.

## Contents

- **Base type** — `ListModel.kt` is the abstract base every model extends: `dataId`,
  `columns` (with the `COLUMNS_ALL = -1` sentinel), and an open `layoutId()` used as the
  LazyList `contentType`/layout-identity key. It's intentionally `open`, not `sealed`, so
  downstream features can add their own renderers.
- **Layout identity** — `RuntimeClassName.kt` declares `expect fun runtimeClassName`,
  with `actual`s in `src/main/java` (`javaClass.name`, JVM/Android) and `src/jsMain`
  (simple name, JS); it backs `ListModel.layoutId()`.
- **Text & label rows** — `SingleTextListModel`, `SmallTextListModel`,
  `NameCaptionListModel`, `NameCaptionValueListModel`,
  `LabelValueListModel`, `LabelRatingStarListModel`, `SectionHeaderListModel`, `SubsectionHeaderListModel`.
  `SectionHeaderListModel(title)` derives `dataId` from the title's hash; pass
  `SectionHeaderListModel(title, dataId = ...)` when two headings can share a title or the id must not
  change with the title.
- **Card and summary rows** — `StatusCardListModel` (a sideways-row card with a leading
  `RowGlyph`, a two-line name, an optional one-line caption and an optional toned `ValueIcon`
  status; `columns = 1`, no `active` field) and `SummaryLineListModel` (a wrapping summary line
  with an optional click action and click label; `columns = COLUMNS_ALL`).
- **Level Bar** — `LevelBarListModel` and its `Level` (`id`, `label`, `value`, `valueText`): a
  bar with one to three overlapping Levels in priority order against a shared `start`
  (default `0.0`) and `end`, with optional `title`, `startLabel`, `endLabel` and
  `barDescription`. `hiddenLevelIds` and `onToggleLevel` are either both absent, so the row owns
  the hidden Levels and starts with all shown, or both supplied, so the screen's ViewModel owns
  them. The constructor rejects zero or more than three Levels, duplicate Level ids, an `end`
  not above `start`, non-finite numbers, and supplying only one of `hiddenLevelIds` and
  `onToggleLevel`. An empty hidden set and ids that match no Level are accepted. Its renderer in
  `:common:ui:composables` draws Excess as stripes and extends the scale and moves the end
  label and divider when a Level passes the end value.
- **Icon / image rows & grids** — `IconNameCaptionListModel`, `IconNameValueListModel` (with `RowGlyph`,
  `ValueIcon` and `StatusTone` for its leading glyph and optional toned value icon),
  `Image/ImageNameCaption*` (`ImageNameCaptionListModel` takes a `RowImageShape`: `CIRCLE`, the
  default, or `PAGE` for documents), `ImageCardListModel` (+ `ImageCardLabel` and `LabelTone`),
  `GridImageListModel` (+ `GridImageSize`), `WideItemListModel`, `HeroImageListModel`.
- **Settings & interactive controls** — `CheckableListModel`,
  `NameCaptionCheckboxListModel`, `DropdownSettingListModel` (with `ofLabels`, `ofEntries` and
  `ofEnum` builders; `toggleExpandedDropdown` in `ExpandedDropdown.kt` keeps at most one open),
  `SliderListModel` (a label line with optional value text and step controls above a slider),
  `StepperListModel` (a label line with a value text between two step controls), `StepControl`
  (one step button's action, enabled state and accessibility description), `EditTextListModel`,
  `ConfirmationListModel`, `CtaListModel`.
- **Form rows** — `TextFieldListModel`, `ButtonListModel` (with `ButtonEmphasis`),
  `FormMessageListModel` (with `FormMessageTone`), `CodeBlockListModel`: the shared rows a form
  screen emits.
- **Containers & sections** — `SectionListModel`, `SubsectionListModel`,
  `HorizontalScrollerListModel`, `CollapsibleDetailsListModel`.
- **State / status rows** — `EmptyStateListModel`, `ErrorStateListModel`,
  `LoadingItemListModel` (+ `LoadingType`), `NotifListModel` (its optional
  `dismissDescription` is the dismiss button's spoken name),
  `NetworkRefreshingListModel`, `NoopListModel` (a filtered-out sentinel that throws if
  rendered).
- **Search** — `SearchHistoryListModel` (`removeDescription` is what a screen reader says for its remove button),
  `SearchResultListModel`.
- **Sheet-music / PDF** — `SheetPageListModel`, `SheetPageCardListModel`,
  `SinglePageListModel`, `ZoomableSheetPageListModel`.
- **Screen chrome** — `TitleBarModel` (title/subtitle/back).

## Why depend on this module

Depend on `:common:ui:components` whenever a feature builds list state — its
list view-model produces `ImmutableList<ListModel>` from these types,
and the appui renderer maps them to Compose. It's the lingua franca between feature state
and the renderer, so both sides depend on it. Because `ListModel` is open, a feature can
also subclass it for a bespoke row without modifying this module.

## Using it

```kotlin
val items: ImmutableList<ListModel> = persistentListOf(
    SectionHeaderListModel(title = "Recently played"),
    ImageNameCaptionListModel(
        dataId = game.id,
        name = game.title,
        caption = game.platform,
        sourceInfo = game.cover,
        imagePlaceholder = Icon.Album,
        clickAction = SageAction.Navigate(/* ... */),
    ),
    CtaListModel(icon = Icon.Plus, name = "Add to playlist", clickAction = /* ... */),
)
```

## Module facts

- **Plugin:** `sage.kmp` + `sage.kmp.js`
- **Targets:** Android + JVM; JS (Node) when built with `-Psage.js`
- **Source set:** `commonMain` (with `src/main/java` = `jvmSharedMain` and `src/jsMain`
  `actual`s for `runtimeClassName`)
- **SAGE/module dependencies (all `api`):** `:common:appcomm`, `:common:images`,
  `:common:pdf`, `:common:ui:icons-api`; `kotlinx-collections-immutable`

## Enum dropdowns

`DropdownSettingListModel.ofEnum<E>(...)` (or `ofEntries` for a subset, reorder or custom row)
builds one option per entry, in the order given, with the option's index as its `dataId` and
`onSelected(entry)` as its click action. `selected` that is `null` or not in the list selects
nothing (`selectedPosition == -1`); resolve stored-value defaults first. Track the open dropdown as
a `String?` in screen state: `toggleExpandedDropdown(current, tapped)` on a header click, `null`
on a pick.

## Active rows

Row models with an `active` field mark the selected row; the built-in renderers in
`:common:ui:composables` expose it as `selected` semantics so accessibility services report the
active row.

## Icon, name and value rows

`IconNameValueListModel(dataId, name, leading, clickAction = SageAction.Noop, value = "",
valueIcon = null, active = false, caption = "")` is a one-line row, and the one to use for just an
icon and a name: `leading` is a `RowGlyph.Registry(icon)`, `RowGlyph.App(key)` (an app glyph looked
up through `SageRenderers.appGlyphFor`, falling back to an `Initial` from the key's first letter) or
`RowGlyph.Initial(text)`; `caption` is an optional one-line caption under the name, empty by
default; `value` is optional text capped at 45% of the row width; and
`valueIcon = ValueIcon(icon, tone, contentDescription)` is an optional 24 dp icon tinted by its
`StatusTone` (`NEUTRAL`, `POSITIVE`, `CAUTION`, `NEGATIVE`, `MUTED`). With `SageAction.Noop` the
row is not clickable. A `ValueIcon` must carry a non-blank content description. An empty caption
leaves the row exactly as the one-line row; a caption makes it the row with an icon, a name, a
caption and a value, whose loading placeholder is `LoadingType.TEXT_CAPTION_IMAGE` (its height
matches the captioned row at 1.0, 1.3 and 2.0 font scale).

## Status card and summary line

`StatusCardListModel(dataId, name, leading, caption = "", statusIcon = null, clickAction = SageAction.Noop)`
is a small card for one item with a status, meant for a sideways row:

- `dataId` is the caller's stable id, never derived from the name.
- `name` is only the item's name; `caption` is one short secondary datum and an empty caption hides
  the line.
- `leading` is a `RowGlyph` (a SAGE icon, an app glyph looked up through `SageRenderers.appGlyphFor`,
  or an initial); `statusIcon` is an optional `ValueIcon` with its tone and spoken description.
- With `SageAction.Noop` the card is not clickable. There is no `active` field.
- `columns = 1`, so a grid gives the card its own cell; in a sideways row it sets its own width.

`SummaryLineListModel(dataId, text, clickAction = SageAction.Noop, clickLabel = null)` is a summary
line that wraps without a line limit, for a module's count line:

- `text` is the line; `dataId` is the caller's stable id.
- With a real `clickAction` the line is tappable and `clickLabel` is what the tap does for screen
  readers; with `SageAction.Noop` it is plain text.
- `columns = COLUMNS_ALL`.

Their renderers are `StatusCard` and `SummaryLine` in `:common:ui:composables`.

## Image card

`ImageCardListModel(dataId, name, sourceInfo, imagePlaceholder, aspectRatio, clickAction,
caption = "", labels = persistentListOf(), pictureWidthDp = null, onPanel = false,
pictureCrop = null)` is a whole picture card for screenshots, scans and posters:

- `aspectRatio` is the picture frame's width / height, so the card's height is known before the
  image loads. `pictureWidthDp` is the picture's real width in dp; the picture never grows past it.
- `caption` is hidden when empty and `labels` (a list of `ImageCardLabel(text, tone)`) are absent
  when empty. `LabelTone` has `HIGHLIGHT`, `NOTICE` and `NEUTRAL`.
- With `onPanel` the picture is centred on a panel, at least 96 dp high, at most Real size.
- `pictureCrop` is an `ImageCrop(left, top, width, height)`, fractions of the picture's width and
  height from its top left: the card shows only that part. Its fractions must be positive and lie
  inside 0..1 (0.001 allowed over the edge for rounding). Without it the card shows the whole
  picture.
- `columns = 1`. There is no `active` field.

Its renderer is `ImageCard`, and its label tag is `LabelTag`, in `:common:ui:composables`.

## Name/caption/value rows

The row puts a name above a caption, with an end-aligned value capped at 45% of the row's width on
the trailing side. Its built-in renderer is in `:common:ui:composables`.

- `NameCaptionValueListModel(dataId, name, caption, value, clickAction, active = false)` is clickable
  as a whole and can be the active row. The name and caption stay on one line each; the value wraps
  to two lines, and a short value stays on one vertically centred line.

## Form rows

`TextFieldListModel`, `ButtonListModel`, `FormMessageListModel` and `CodeBlockListModel` are the
rows a form screen emits, each with a built-in renderer in `:common:ui:composables`.
`TextFieldListModel` is a labelled, single-line text field with optional `placeholder`,
`supportingText` and `isError` states; `ButtonListModel` is a full-width filled
(`ButtonEmphasis.PRIMARY`, default) or outlined (`SECONDARY`) button, `rows` (default 1) button rows
tall; `FormMessageListModel` is a line of `INFO` (default), `HEADING` or `ERROR` text;
`CodeBlockListModel(text, dataId, label = "")`
is a selectable monospace block for a command, path or other text the user copies exactly. It keeps
its line breaks, wraps anywhere without truncating or scrolling sideways, and takes an optional
label above the block; it is not clickable and sends no actions. Use these instead of
`EditTextListModel` or `CtaListModel`:

- `EditTextListModel` is a self-contained inline edit with its own cancel/submit buttons that
  reports once on submit; its renderer keeps the typed text until the row leaves the list. A form field has no buttons of its own, reports every keystroke and can
  be masked or reset by the reducer.
- `CtaListModel` is an icon-and-text clickable row with no disabled or emphasis state. Its optional
  `value` is one short fact about the action, such as a download's size, drawn at the end of the row;
  the name takes the remaining width and ends in an ellipsis. With no value it is the icon and name alone.

**Stable ids.** A field's `id` identifies it in
`SageAction.TextFieldChanged(id, text)` / `SageAction.TextFieldDone(id)` and is its `dataId`. A
button's, a message's and a code block's `dataId` are the caller's own stable ids, never derived
from the label or text, so a changing label or text keeps the row in its list slot. Ids must be unique within the screen's
list across row types; derive them from stable names rather than text that changes or is
translated.

**Seeding and `resetKey`.** The renderer holds what the user types locally so a keystroke echoes on
the same frame. `text` seeds that local value on first render and again whenever `resetKey`
changes, placing the cursor at the end. A new `text` with the same `resetKey` is ignored on purpose
so the reducer's stored copy does not fight typing; to replace what is typed, set `text` and bump
`resetKey`. The field-level states (`placeholder`, `supportingText`, `isError`) are plain model
state not tied to `resetKey`, so the reducer can set or clear an error while the user types without
disturbing the text, cursor or focus.

**Field error or `ERROR` message row?** Use `isError = true` with `supportingText` when the problem
is with that field's value and the user fixes it there (too short, wrong format, already taken).
Use a `FormMessageListModel` with tone `ERROR` when the problem is with the submission as a whole
or cannot be pinned on one field (wrong credentials, server unreachable). A screen may use both at
once; the error wording is always the feature's own string.

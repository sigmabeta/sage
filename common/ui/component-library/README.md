# `:common:ui:component-library`

> A drop-in debug component gallery: a pure `ListModel` catalog, a reducer for its live controls, and
> a tiny style host.

Any SAGE app can wire this into its debug menu to see every built-in renderer in the list, grid and
detail-style (staggered) layouts, tweak five of the `SageRendererStyle` tokens live, and see the loading,
empty and error states. Everything except `ComponentLibraryHost` is Compose-free (no `Dp`, no
`@Composable`), so plain KMP feature modules can hold the config in their state.

## Integration recipe

```kotlin
// 1. State and ViewModel: ready-made. Pass your title and, optionally, your own rows.
val state = ComponentLibraryState(
    titleOf = { strings -> TitleBarModel(strings.getString(MyStringId.GALLERY), shouldShowBack = true) },
    extraRowsOf = ::myRows, // (StringProvider) -> List<ListModel>; ids from componentLibraryExtraId
)
class GalleryViewModel(stringProvider: StringProvider) :
    ComponentLibraryViewModel(stringProvider, state)

// 2. Screen: collect the ViewModel's rendered ListStateActual (every SAGE list VM exposes one) and
//    wrap the app's list screen.
val uiState by viewModel.uiStateActual.collectAsState()
ComponentLibraryHost(uiState.listItems) { MyListScreen(viewModel) }
```

`ComponentLibraryState` reports the layout's column type and returns
`componentLibraryItems(config, extraRowsOf(stringProvider))`. `ComponentLibraryViewModel` is a
`ListViewModel` that forwards `ComponentLibraryAction`s to `reduce` and ignores every other action.
Nothing is contributed to a DI graph: the app constructs the ViewModel or subclasses it, and owns its
ViewModel key. What `ListViewModel` leaves optional (`analytics` with `screenIdentifier`, `scheduler`,
`derivationDispatcher`, `loadDelayMillis`) is overridden in a subclass; so is any extra action:

```kotlin
class GalleryViewModel(stringProvider: StringProvider, override val analytics: Analytics) :
    ComponentLibraryViewModel(stringProvider, state) {
    override val screenIdentifier = MyScreens.GALLERY

    init {
        sendAction(SageAction.InitNoArgs)
    }
}
```

`titleOf` and `extraRowsOf` are compared by reference (the state is a data class): keep each in one
property rather than writing a new lambda per state. Apps that want the pure catalog only (no ViewModel)
use `componentLibraryItems` and `reduce` directly, as before; the ViewModel adds no dependency, since
`:common:list` was already an `api` dependency.

No typed state flow is needed: `componentLibraryItems` appends the live style as the last item, an
invisible `ComponentLibraryStyleListModel` carrier row, and `ComponentLibraryHost(items)` reads it
back with `componentLibraryStyleOf(items)`. (If you hold the config directly, use the
`ComponentLibraryHost(style)` overload.) The carrier renders as a zero-size `Spacer`; note that
`GridScreen`'s fixed-column grid adds its 8 dp vertical gap before it, so the grid layout ends with
that much extra space.

## Ids

- The catalog's explicit ids live in `1_000_000..1_999_999` (the style carrier is `1_000_999`).
- Build ids for your own rows with `componentLibraryExtraId(index)` (`2_000_000 + index`); they
  can't collide with the catalog's explicit ids.
- Some catalog ids are hash-derived from text (image cells, dropdown setting ids) and can't be
  reserved: don't reuse the catalog's section titles or `cl-` setting ids.
- `componentLibraryItems` walks the whole tree (including scroller, section and subsection
  children) and throws `IllegalStateException`, naming each duplicate id and its models, if any
  `dataId` repeats. `ListState.toActual` catches exceptions from `toListItems` and shows an error
  row, so in an app a collision is a visible error; in a unit test calling `componentLibraryItems`
  directly it is a thrown exception.

## App-specific rows

Pass your own `ListModel`s as `extraSamples`; they follow the catalog under an "App rows" header,
unchanged. They render through your `SageRenderers.contentFor`, which `ComponentLibraryHost` preserves.
Give them `dataId`s from `componentLibraryExtraId` (see Ids above).

## Why the labels are English literals

This is a debug-only developer tool, so its labels
("Controls", "Grid cell corner: 16 dp", ...) are plain English and add no `StringId`s to your string
table. Don't ship it in a user-facing surface.

## Notes

- The list layout includes two Level Bar samples (`LevelBarListModel`): a plain titled row with
  three Levels, start and end labels and its legend, owned by the row, and a ViewModel-owned one
  with Excess past a lower-priority Level and past the end value, showing stripes, an extended
  scale and the divider. Tapping its legend items sends `ComponentLibraryAction.ToggleLevel`,
  and the reducer updates `ComponentLibraryConfig.hiddenLevelIds`. Use the row-owned mode when
  the choice belongs to the row; use the ViewModel-owned mode when the screen's state must own
  it and survive navigation or other screens.
- The list layout includes a Form rows section: one text field per sample state (empty with
  placeholder, filled, supporting text, error, masked password and disabled), buttons for each
  emphasis and enabled state, one form message per tone, and code blocks with and without a
  label. The buttons send `SageAction.Noop` and the ViewModel ignores the text field actions, so
  typing and pressing are harmless.
- The list layout includes a `StatusCard / SummaryLine` section showing the status card with
  registry, initial and app glyphs, captions, status tones and a plain variant, and the summary
  line both tappable (with a click label) and plain.
- The list layout includes an `ImageCard` section: a whole card with every label tone and a
  caption, a component on a panel at its real width, a plain card with no labels or caption, and
  a card showing only part of its picture.
- The sample text comes from `componentLibraryContent(seed)`: `StringGenerator` on JVM/Android,
  deterministic placeholders on JS. Pass the same seed for the same text.
- `ComponentLibraryHost` forces `LocalInspectionMode = true`, so the catalog's synthetic `SourceInfo`s
  draw preview art instead of attempting image loads.

# `:common:ui:settings-screen`

> The shared SAGE settings screen: standard general settings (theme, version, build date and
> developer options) plus app-contributed rows and sections.

The state, actions, events, contribution API and ViewModel base are Compose-free; only
`SageSettingsContent` is a composable host. Each app contributes its own rows as `ListModel`s and
keeps its own storage, strings, actions and detail screens.

## Contents

| File | What it is |
| --- | --- |
| `SageSettingsAction.kt` | Actions SAGE's rows emit: `ThemeSelected`, `DropdownExpandClicked`, `BuildDateClicked`, `ListItemOverlayToggled` and `ComponentLibraryClicked`. |
| `SageSettingsEvent.kt` | One-shot effects SAGE emits: `OpenComponentLibrary`. |
| `SageSettingsContribution.kt` | `SageSettingsContribution`, `SageSettingsSection` and `SageSettingsContext` (including `expandAction`). |
| `SageSettingsState.kt` | `ListState` with `ColumnType.One`, the fixed section order, SAGE's standard rows and the app's contribution. |
| `SageSettingsViewModel.kt` | Open `ListViewModel` base that collects the shared settings flows, handles `SageSettingsAction`s and forwards app actions. |
| `SageSettingsContent.kt` | Compose host that renders the state through `AdaptiveListScreen` with the 640 dp row cap. |

## Why depend on this module

Depend on `:common:ui:settings-screen` when an app's Settings screen should use the shared layout,
standard Theme row, Version/Build date rows and Developer unlock, while adding its own sections and
rows. The module owns the standard rows' storage model (`:common:settings:general`) and its string
ids (`SageSettingsStringId` in `:common:ui:strings`).

## Integration recipe

```kotlin
// 1. Contribution: build rows from the app state and the current screen context.
val contributionOf: (SageSettingsContext, MySettingsState) -> SageSettingsContribution = { context, state ->
    SageSettingsContribution(
        appearanceRows = listOf(/* font, colour or other appearance rows */),
        sections = listOf(
            SageSettingsSection(
                title = strings.getString(MyStringId.SIMULATION),
                rows = simulationRows(state, context.expandAction),
            ),
        ),
        aboutRows = listOf(/* licenses, website and similar rows */),
        developerRows = listOf(/* app-specific debug switches */),
        componentLibrary = true,
    )
}

// 2. ViewModel: subclass the open base and own your ViewModel key.
class MySettingsViewModel(
    stringProvider: StringProvider,
    dispatchers: SageDispatchers,
    generalSettingsManager: GeneralSettingsManager,
    debugSettingsManager: DebugSettingsManager,
    appInfo: AppInfo,
) : SageSettingsViewModel<MySettingsState>(
    stringProvider = stringProvider,
    dispatchers = dispatchers,
    generalSettingsManager = generalSettingsManager,
    debugSettingsManager = debugSettingsManager,
    appInfo = appInfo,
    contributionOf = contributionOf,
    initialAppState = MySettingsState(),
) {
    override fun handleAppAction(action: SageAction) {
        // Handle the app's own row actions; call updateAppState to change appState.
    }
}

// 3. Screen: a tabless pushed screen from ShellTopBarOptions.onMenu. Wrap the host with the app's
//    shell title report, uiEvents collection (snackbars/navigation) and renderer setup.
@Composable
fun SettingsContent(viewModel: MySettingsViewModel) {
    val state by viewModel.uiStateActual.collectAsState()
    SageSettingsContent(state = state, actionSink = viewModel)
}
```

Use `SageEvent.ShowSnackbar` events in the shell's snackbar host and handle
`SageSettingsEvent.OpenComponentLibrary` by navigating to the app's component gallery.
Resource-backed apps add the 16 `SageSettingsStringId` entries (lowercased enum names as resource
keys) to their string table and id list alongside `SageComponentStringId.entries`; map-backed apps
merge `SageSettingsStrings.english` alongside `SageComponentStrings.english` in the app's
`StringProvider` so the screen's title, sections and SAGE rows resolve. At the app root, collect
`GeneralSettingsManager.getThemeMode()` and pass the result to `SageTheme(darkTheme = ...)` (see
the Theme mode section of `:common:settings:general`'s README). `analytics` and `screenIdentifier`
stay available for subclasses to override, as with any `ListViewModel`.

`SageSettingsState.contributionOf` is compared by reference (it is a data class): keep one function
instance in a property and pass it every time; `copy` preserves it.

## App contributions and ids

The section order is fixed:

1. **Appearance**: SAGE's section header, Theme dropdown, then `appearanceRows`.
2. **App sections**: each `SageSettingsSection`'s `title` header (emitted by SAGE) then its `rows`,
   in the order listed.
3. **About**: SAGE's section header, Version and Build date when `appInfo` is non-null, then
   `aboutRows`.
4. **Developer**, only while `developerVisible` is true: SAGE's section header, the List item
   debug overlay row, the optional Component library row, then `developerRows`.

App rows are plain `ListModel`s using SAGE's existing renderers. The `SageSettingsContext` carries
the current `expandedDropdownId`, `isDeveloperVisible` and `expandAction(settingId)` so app
dropdowns share the single-open-dropdown rule. Rows can supply their own `dataId`s; keep them
unique.

- SAGE's setting ids use the `sage.settings.` prefix: Theme is `sage.settings.theme`, the overlay
  row is `sage.settings.debug.list_item_overlay`, and the Component library row hashes
  `sage.settings.component_library`.
- Apps must not reuse the `sage.settings.` prefix.
- Apps must not repeat any of SAGE's visible section titles or labels (`Appearance`, `About`,
  `Developer`, `Version`, `Build date`) for their own rows or section titles. SAGE's section
  headers and Version/Build date `LabelValueListModel` rows hash their visible (localized) text,
  so a duplicate `dataId` makes `ListState.toActual` render its standard error row instead of the
  list. Put rows into SAGE's sections through the slots above.
- Dropdown and checkbox rows hash their `settingId`; Version and Build date hash their labels.
- Keep copy to a name and at most one short caption; names and captions stay one line and
  ellipsize.

## Developer options and the list-item overlay

The Developer section is hidden until `DebugSettingsManager.getShouldShowDebug()` is true. Tapping
Build date five times (or Version when the app has no build time) toggles it, writes
`setting.debug.visible` through `DebugSettingsManager.setShouldShowDebug`, resets the in-memory tap
counter and emits a snackbar saying whether developer options were shown or hidden. The tap counter
lives in screen state, is not persisted and resets when the screen is left.

SAGE's Developer section includes the List item debug overlay row, backed by
`DebugSettingsManager.getShouldShowListItemOverlay()` / `setShouldShowListItemOverlay(Boolean)`
under `setting.debug.listitem.overlay` (default `false`). While the stored value is still loading
(`listItemOverlay == null`) the row shows a progress indicator and taps are ignored. Selecting a
theme or flipping the overlay updates screen state immediately and writes storage; the app's root
applies the theme or overlay from the flows it collects.

To paint the overlay in the app, provide the effective flag to `SageRenderers` at the root: create
`ListItemOverlayProvider` (in `:common:debug`) with the app's `DebugSettingsManager`, app scope and
`SageDispatchers`, collect its `showListItemOverlayFlow` (the stored preference AND developer
options being visible), and pass it as `showListItemDebugOverlay` to `SageRenderers` through
`ProvideSageRenderers`/`LocalSageRenderers`. Hiding developer options clears the overlay while the
stored preference remains on.

## Width classes and the 640 dp cap

`SageSettingsContent` takes a `WidthClass` (defaulting to `currentWindowWidthClass()`), `sideMargin`
(default `16.dp`) and renders through `AdaptiveListScreen`. `SageSettingsState` reports
`ColumnType.One`, so the screen is always a single list:

- Compact widths get full-width rows inside the side margins.
- Wider windows cap each row at 640 dp and centre it.

The cap is applied per row inside the host's item content: a full-width wrapper with a centred
inner box constrained to 640 dp. The `LazyColumn` itself stays full width, so scrolling works
anywhere in the window.

## Storage keys

| Key | Manager | Values |
| --- | --- | --- |
| `setting.general.theme` | `GeneralSettingsManager.getThemeMode()` / `setThemeMode()` | `LIGHT`, `DARK`, `SYSTEM` (`ThemeMode.DEFAULT` is `SYSTEM`). |
| `setting.debug.listitem.overlay` | `DebugSettingsManager.getShouldShowListItemOverlay()` / `setShouldShowListItemOverlay()` | `true` / `false`, default `false`. |
| `setting.debug.visible` | `DebugSettingsManager.getShouldShowDebug()` / `setShouldShowDebug()` | `true` / `false`, default `false`; toggled by the five-tap unlock. |

## Module facts

- **Plugin:** `sage.kmp` + `sage.kmp.js` + `sage.compose.kmp` + `sage.compose.uitest`
- **Targets:** Android, JVM, JS
- **SAGE/module dependencies:** `:common:appcomm`, `:common:list`, `:common:ui:components`,
  `:common:settings:general`, `:common:appinfo`, `:common:ui:strings` (`api`); `:common:time`,
  `:common:ui:list-screens`, `:common:ui:composables` (`implementation`)
- **Tests:** `SageSettingsStateTest` and `SageSettingsViewModelTest` cover state rendering and the
  ViewModel; `SageSettingsContentTest` drives the host with `runComposeUiTest` on the JVM.

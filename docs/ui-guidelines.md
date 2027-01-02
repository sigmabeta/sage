# UI guidelines

These are the UI guidelines for every SAGE Compose UI (Android, desktop JVM and Kotlin/JS).
[`CODING_STANDARDS.md`](../CODING_STANDARDS.md) holds the architecture rules; module READMEs describe
the components named here; `sage-sample` is the worked reference.

## Start from the SAGE scaffold

- Every SAGE app uses the SAGE scaffold from the first screen of the project, even before it has a
  second destination: `SageTabShell` over `SageNavScaffold` (`:common:ui:tab-shell`,
  `:common:ui:nav-scaffold`).
- A single tab keeps the shell with the nav bar/rail hidden by passing
  `defaultChrome = ShellChrome(showNavBar = false)` to `SageTabShell`; the top bar still shows the
  menu. A second top-level destination becomes a tab, not a bespoke shell.
- A navigation label is one word of at most 10 characters; the screen's own title may be longer.
  With five items on a 360 dp wide phone, some 9-letter labels already wrap, so keep them shorter
  there.
- The shell owns the composition root, tabs, top bar, chrome and insets. Screens report chrome and
  title through `ShellChromeScreen`, `RequestShellChrome` and `ReportShellTitle`.
- Never build a screen-local scaffold, top bar or navigation inside a feature.
- A surface before the shell (a sign-in gate, say) uses `SageTopBar` directly and follows the same
  top-bar rules.

## The top bar

- Every in-shell screen shows the top bar (`SageTopBar`, drawn by `SageTabShell`). Its leading
  control is exactly one of two:
  - `TopBarLeading.Menu` on a top-level screen, opening the settings screen;
  - `TopBarLeading.Back` when the screen is not top level (pushed on a tab stack, or a tabless
    screen).
- Wire `ShellTopBarOptions.onMenu` so the menu opens the settings screen; the shell never uses
  `TopBarLeading.None`. Trailing `actions` stay for screen-specific actions.
- A tab root that reports a title passes `shouldShowBack = false` so the bar keeps Menu.
- The shared `SearchScreen` hides the shell top bar (`showTopBar = false`) and its own bar (search
  field with Back) is the screen's top bar, so there is only one bar and one Back.
- Immersive exception: a full-screen media player or document viewer may hide the top bar and nav
  chrome (`ShellChrome(showTopBar = false, showNavBar = false)`). It has no floating or in-content
  back control: tapping the content brings the SAGE chrome back, and platform Back (Escape/Back on
  desktop) leaves the screen. A document viewer gets this from `:common:ui:viewer-controls`,
  and an image viewer from `:common:ui:image-viewer`, which draws the SAGE top bar itself.
- No second top bar or header row inside content.

## Screens show controls and data, not prose

- Avoid static explanatory prose: no paragraphs explaining what the app or screen does. Labels,
  titles, button text, one-line captions, empty-state text and setting descriptions are fine. Longer
  explanations belong on a detail or help/about screen, not on the working screen.
- Loading, empty and error states use SAGE's standard list rows (`EmptyStateListModel`,
  `ErrorStateListModel`, `LoadingItemListModel`) with short text.

## Low-detail lists link to detail screens

- Prefer low-detail list rows that open a detail screen over dense lists showing everything. A row is
  a name and at most one short caption or value; the detail screen carries the rest.
- `*NameCaption*` rows are the default row family. One datum per field:
  - `name` is only the item's name; `caption` is one short secondary datum.
  - Never join, template or pack several values into one `name` or `caption`: no `"A · B"` separators
    combining facts, no counts appended to a kind, no list of several names, no "and N others".
  - When a row needs one more fact, use the model's own `value` slot (`NameCaptionValueListModel` /
    `*Value*` rows, or `CtaListModel.value`) or a model whose fields match the data; otherwise move
    the extra data to the detail screen.
- No trailing chevrons or arrows on list rows, clickable cards or settings rows: do not add a trailing
  `Icon.Forward`/chevron or a `valueIcon` arrow to show a row opens something. Expand/collapse carets
  of shared expanding components, status icons and explicit icon buttons are not row-navigation
  chevrons and stay.
- Detail screens: a pushed detail screen has its title in the top bar with Back, key actions and
  facts near the top, fuller data below composed from existing SAGE rows and components; still no
  prose paragraphs.

## One pane by default

- A screen shows one pane at every window width. Tapping a row pushes its detail screen on a tablet or
  desktop window, just as on a phone. A wide window gives the content more room; it is not a reason to
  show more at once.
- On a wide window, a single column of rows (`ColumnType.One`) is centred and at most 640 dp wide. Do not
  stretch rows across the window or fill the space with a second pane.
- One pane can still use several columns: image-led lists and detail screens with several sections may
  flow into a grid through their `ColumnType` (`Regular` or `Staggered`).
- Two panes (`ListDetailLayout`) are an exception for power-user tools, where the main job is going
  through many items in turn, or watching a list while acting on one of its items. The app's design
  says why it needs them. Having a list and a detail is not a reason.
- Never use two panes where the user's attention belongs elsewhere, such as practising, playing or
  reading music.
- Where the exception applies, `ListDetailLayout` shows both panes on expanded windows and the detail is
  pushed on narrower ones. The detail pane keeps the list screen's top bar.

## Settings are reached from the top bar menu

- Settings are reached from the top bar's menu (`ShellTopBarOptions.onMenu`), never as a tab.
- The shared SAGE settings screen (`:common:ui:settings-screen`) holds the standard general settings
  (backed by `:common:settings:general`) and app-contributed sections.
- Push the shared settings screen as a tabless screen (see `:common:ui:tab-shell`) from the menu,
  building the app's rows and sections through `SageSettingsContribution`. An app-only settings
  screen, when one is still needed, is pushed the same way and built from the shared setting rows
  (`DropdownSettingListModel`, `NameCaptionCheckboxListModel`, `SliderListModel`,
  `StepperListModel` and the form rows).

## Theme, components and adaptivity

- Use SAGE's theme and typography (`:common:ui:theme`, `:common:ui:typography`) and shared components;
  no app-local colours, type scale, top bar or bespoke row renderer where a shared one exists.
- Layout follows the screen's `ColumnType` and window width class, in one pane unless the app is an
  exception under [One pane by default](#one-pane-by-default).
- Icon-only actions take their accessibility description from the app's string table; feedback uses
  the shell's snackbar host.
  - **Exception:** `HorizontalScroller`'s row arrow buttons are hidden from accessibility services,
    are not focus stops and take their description from no string. They appear only under a mouse,
    duplicate the row's own scroll action, and clicking one does not move focus. They are
    pointer-only, so every app does not need two more strings for them.

## Reuse existing SAGE UI components first

Use a SAGE UI component whenever one meets the need. Create a new one only when no existing
component does.

- Search SAGE's shared UI modules before writing a screen-local composable. An app-local wrapper is
  fine when it configures a SAGE component for that app's data; a replacement is not.
- If a new component is needed, it belongs in SAGE, not the requesting app. Keep it app-agnostic,
  with its README and tests, per
  [Use the sample as the reference](../CODING_STANDARDS.md#use-the-sample-as-the-reference).
- Keep a component in the requesting app only when there is a strong case that no other app would
  ever need it. "Only this app uses it today" is not that case.

## Screenshot tests are fixtures, not running screens

- A `:features:<x>:screenshot` module is an Android-only test leaf. Its previews render a hand-built
  `ListState` through the shared preview harness; they never construct a ViewModel, collect a
  repository, read the clock or DI, or exercise the simulated delay.
- Build fixture rows with the deterministic fake generator plus the shared string provider and
  theme. Hardcoded names and captions, or a per-module theme copy, make a golden drift for reasons
  unrelated to the UI.
- Add both halves of a state: a `@DevicePreviews` composable and a matching Paparazzi `@Test`.
  Check goldens with the check task; record only for an intentional UI change.
- Build an `LCE.Error` fixture with `screenshotError()` from the screenshot harness. Error rows show
  the exception's first stack frame, so a plain exception would put the fixture's file and line in
  the golden.
- The screenshot module is never a runtime dependency of an app.

### Presenting screenshots for review

When an agent presents screenshot changes to the user, it presents the montages
(`golden | diff | new`) that `sage/scripts/paparazzi-diff.sh` writes to `build/paparazzi-review/`:

- Run it from the app root before recording or committing goldens. The baseline is `HEAD`, so
  committed changes rank as unchanged, and without `--keep` (including with `--no-record`) the run
  discards every uncommitted golden, even ones that predate it.
- Add `--changes <dir>` to also collect every changed, added and removed screenshot as untouched
  before/after images plus a `manifest.json` for another tool to present; it defaults to the
  `cleanRecordPaparazziDebug` task so goldens of deleted tests are reported as removed. See
  [`scripts/paparazzi-diff.md`](../scripts/paparazzi-diff.md).
- Set `--top` above the number of goldens so every diverged screenshot gets a montage; the default
  covers only the worst five.
- A new golden has no montage and is deleted without `--keep`. Rerun with `--keep` and present the
  golden itself.
- Look at each montage, then give the user its absolute path, its AE% and whether the change is
  intended. Group screenshots that show the same change, and list every path in the group.
- If the script exits nonzero, report the failure and say the set is incomplete.
- Wait for the user's approval before committing re-recorded goldens.

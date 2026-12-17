# Coding standards

These are the app-architecture rules for applications built on SAGE. ktlint, detekt and Android
lint already enforce formatting and the mechanical rules; this file covers the structural judgement
calls they cannot. The canonical worked example is the SAGE Sample app (`sage-sample`): read its
README and module READMEs before starting a new app or screen.

## SAGE apps are one app with different features

Apps built on SAGE should work, look and feel largely as if they were the same app with a different
subset of features. What differs between two apps is what each one does, not how it is built or
how its common parts behave.

- Avoid divergence from the other apps wherever possible: no bespoke UI patterns or components
  where a shared one exists, no library versions outside the shared catalog, no build tools,
  plugins or scripts that the other apps could not also use.
- Before solving a problem locally, check how SAGE and the sample already solve it and do the same.
  If the shared answer is not good enough, improve it in SAGE so every app gets the change; do not
  fork it in one app.
- A divergence that is genuinely required by what the app does is stated where it lives (the
  module README or an ADR), with the reason. "It was quicker" is not a reason.
- A divergence found after the fact is a defect, not a style note. Record it when it is found and
  reconcile it as soon as possible, either by moving the app onto the shared way or by moving the
  better way into SAGE and every app onto that.

## Apps are KMP-first

SAGE is a Kotlin Multiplatform stack. Treat multiplatform as the default and the platform as the
exception.

- Any module that holds app behaviour is a KMP module (`sage.kmp`, plus `sage.compose.kmp` when it
  has UI and `sage.kmp.js` when the browser app must consume it). Screens, ViewModels, navigation
  policy, models, strings and business rules live in `commonMain`.
- An application module (`:apps:android`, `:apps:jvm`, `:apps:js`, `:apps:server`) is a composition
  root and should stay as small as possible. Platform-specific responsibilities it may keep:
  - the entry point and window lifecycle;
  - the Metro dependency graph and the binding of platform seams;
  - the platform storage backend, HTTP client and local-storage implementation;
  - platform Back input and bundled font or resource loading.

  If a piece of code is not inherently platform-specific, it does not belong in an app module.
- Write platform-specific code (`androidMain`, `jvmMain`, `jsMain`) only when absolutely necessary —
  that is, when the platform API forces it. Define the seam once in `commonMain` and supply an
  `actual` per target; never fork a whole screen or ViewModel per platform.
- Place code in the narrowest source set it compiles in: pure Kotlin in `src/commonMain/kotlin`,
  code that needs `java.*` in `src/main/java` (the shared `jvmSharedMain` source set), and genuine
  platform code in `androidMain`/`jvmMain`/`jsMain`.
- Never duplicate shared code between apps. Move it into a shared module (`:core:*`, a feature's
  `:api`/`:real`, `:core:ui:*`, `:core:strings:*`) and let each app bind it. An app may keep only
  the pieces the other apps cannot share.
- A shared contract must compile for every target its consumers use. If an implementation needs a
  JVM-only dependency, keep it in its own module and bind a target-appropriate implementation;
  never make a feature module or repository interface depend on it.

## List and grid screens load through a repository abstraction

Every list or grid screen gets its content from a repository interface; the screen never owns a
data source.

- Define the interface in the feature's or domain's `:api` module. Return SAGE `LCE` values
  (loading / content / error), and take an explicit pagination window (`load(offset, limit)`) when
  the screen pages. Empty is a content state, and a missing item or a failure is a repository
  result or typed error — not an exception thrown into the UI.
- The ViewModel receives the repository through Metro and maps its results into the screen's
  `ListState`. `toListItems` only shapes rows: it does not generate data, filter over a whole
  catalog, or fetch.
- A feature module must not import a demo generator, a fixture, an HTTP client or a platform data
  source. Only the app graph and the `:di` module know which implementation is bound.
- Keep each implementation in its own module, and provide a deterministic `:fake` for tests. A
  local/demo implementation and a remote implementation are separate modules so the native and
  browser apps can bind the same interface to different backends without a feature knowing.
- Every model that represents a domain row gets a stable `dataId` derived from the domain identity,
  and ids must be unique within the screen. Never use the row index: SAGE throws on duplicate ids at
  render time, and a positional id breaks selection, diffing and paging.
- A paged screen declares SAGE's `PaginationType` and fetches windows. Appending or prepending must
  dedupe by the domain id, keep the rows already on screen when a page fails, and stop at a short
  or empty page.
- Represent loading, empty and error as `LCE` and render them with SAGE's standard list rows. Route
  `LCE.Error` through the state's own `error(operationName, error)` helper before the generic
  helper, so the operation name and cause survive (see `:common:list`'s error caveat).
- The sample is the reference: `:core:repository:api` holds the interfaces,
  `:core:repository:demo` and `:core:repository:remote` hold the implementations, and the
  `listitems`, `browse` and `search` features read them through their ViewModels. Its screenshot
  modules build a `ListState` by hand rather than calling a repository.

## Split a logical module into api, fake, real and di variants

A logical module is a directory that fans out into suffixed Gradle modules. Keep the contract and
each implementation apart so a consumer can depend on the contract without dragging in a backend.

| Variant | Contains | Builds |
|---|---|---|
| `:api` | Interfaces, value types, DTOs, route keys, state/action types, string ids | KMP (`sage.kmp`); this is the only variant other modules depend on for types |
| `:real` | The production implementation of `:api` | KMP; use `androidMain`/`jvmMain`/`jsMain` only for a genuine platform seam |
| `:fake` | Deterministic, in-memory test doubles implementing `:api` | KMP; no I/O and no clock |
| `:di` | Metro bindings that select the implementation | The targets its consumers need; plain `sage.di` setup, no logic |
| `:native` | Build/packaging companion for a `:real` that wraps a native library | Android-only CMake/NDK leaf; host targets build the same source tree, unless the platform library exists only on Android (see the exception below) |

A feature with Paparazzi goldens adds an Android-only `:screenshot` companion. It is a test module
and never a runtime dependency.

Rules:

- Dependencies flow `:api` ← `:real`/`:fake` ← `:di` ← app. A feature depends on `:api`, never on
  `:real` or `:fake`; only the app graph and `:di` choose an implementation.
- Name the Gradle paths by role: `:features:<screen>:{api,real,fake,di}` or
  `:core:<domain>:{api,real,fake,di}`. Route keys and the screen's public state/action types live in
  `:api`.
- Create only the variants the module needs, and omit a variant rather than leave an empty module.
  Never put an interface and its production implementation in the same module.
- `:di` is a binding container: Metro contributions and `@Provides` only. It owns no business
  logic, screen state or rendering.

A `:real` that wraps a native core adds a `:native` companion. It is build and packaging glue, never
an API:

- `:real` declares it `runtimeOnly` for Android and, when the platform library is host-buildable,
  host-builds the same native source tree for the JVM target. Nothing compiles against `:native`.
- The JNI surface is one thin object of `external` functions plus `loadNativeLib`; no pointer, handle
  or platform type escapes into `commonMain`.
- Every native call is confined to one thread. Shared code owns the dispatcher and the lifecycle, and
  a test asserts the confinement. An Android-only leaf has no shared code to hand them to, so the
  platform implementation (`androidMain`) owns the render thread and its lifecycle.
- A native change is verified on host and device by rendering the same corpus through both builds and
  diffing the output.

An Android-only native leaf whose platform library exists only on Android — an Oboe audio stream, for
example — keeps no host build: there is no host implementation to build against, so the host-build
and host-versus-device corpus rules above do not apply to it. It still follows the thin JNI object and
the one-thread confinement with its test, and a device test opens the real stream. Helper code that
serves only the Android stream — a portable ring buffer that feeds it, say — may ship without a host
test, since no host consumer builds it; a helper that a host consumer also builds keeps its host test.
Its README states that it has no host build and why. The exception is only for a platform library that
is genuinely Android-only; a core that compiles for the host keeps the host build and the corpus diff.

## DI is Metro, and screen ViewModels are screen-scoped

- DI is Metro (`dev.zacsweers.metro`), with `AppScope` (`:common:di`) as the application scope. Do
  not introduce Hilt or Dagger.
- A screen ViewModel is contributed with
  `@ContributesIntoMap(AppScope::class, binding = binding<ViewModel>())` + `@ViewModelKey` and
  resolved with `metroViewModel<…>()`. Do not add a per-screen graph accessor. A list or grid screen
  extends `:common:list`'s `ListViewModel`, directly or through the app's own subclass.
- The app-scope contribution is a factory, not the instance. The screen's `ViewModelStore` owns the
  instance: it survives while the screen stays in the back stack and is cleared when the screen is
  popped. Never mark a screen ViewModel `@SingleIn`; popping and re-pushing must build a fresh one.
- State a tab root owns and a screen pushed above it shares (a selection and its pushed detail)
  lives in one ViewModel resolved from the tab's shared store, `shellTabViewModelStoreOwner()`
  (see `common/ui/tab-shell/README.md`), not in an app-scoped singleton or a hand-off between two
  ViewModels.
- `viewModelScope` owns the screen's work. App-lifetime services are `@SingleIn(AppScope::class)`
  and are injected into the ViewModel.

## The feature owns state; the app owns the shell

- A feature module owns its screen's state machine: a `ListState` subclass, a ViewModel, actions
  and analytics. It does not render, navigate, or know about the host platform.
- The shared shell resolves the ViewModel, observes `uiStateActual`, and renders it with SAGE's
  `ListScreen` or `GridScreen`. It owns the composition root, tabs, top bar, chrome and insets.
- Features emit `SageEvent`s (`NavigateTo`, `NavigateBack`, …); the app translates them through
  shared policy. Never navigate from a feature module or import the navigation library into one.
- Back is one policy shared by the top-bar arrow, platform Back and `SageEvent.NavigateBack`. Do
  not implement a second back stack in an app or feature.
- Derive chrome from the active screen's `ListStateActual.title` and layout from its `ColumnType`
  plus the window width class: one column renders `ListScreen`, more render `GridScreen`. Keep that
  policy in a shared pure module, not in each app.
- The host sends exactly one foreground `Resume`/`Pause` pair per visible screen. `ListViewModel`
  coalesces SAGE's title-change `Resume` so feature side effects do not run twice.
- Route arguments are typed values passed to the screen and ViewModel. Do not parse route strings
  inside a feature or reach for `SavedStateHandle`.

## Configuration changes recompose; they do not recreate the Activity

Android apps built on SAGE handle configuration changes in place instead of recreating the Activity.
Apps opt in by declaring `android:configChanges="allKnown"` on every Activity in the Android
manifest. This requires compileSdk 36+: aapt2 expands `allKnown` to the configuration types known at
the app's targetSdk, so a configuration type added in a later platform can still recreate the
Activity until targetSdk is raised. Never combine it with `resourcesUnused`.

- Opting in is a promise: orientation, window and multi-window size, keyboard, locale, layout
  direction, font scale, density and uiMode/night mode changes leave the same Activity and
  composition alive. Process death and restore, task relaunch, and an explicit Activity
  `recreate()` create a new Activity instance, while `finish()` tears it down; apps handle those
  flows as before (`savedInstanceState`, a fresh Activity instance, and deep-link guards).
- Compose code derives configuration-dependent values from snapshot-state-backed locals during
  composition (`LocalConfiguration`, `LocalResources`, `LocalDensity`, `LocalLayoutDirection`,
  `LocalWindowInfo`, `LocalContext`, `isSystemInDarkTheme()`, `stringResource`, etc.). Do not cache
  configuration, resource, density, locale or zone values in an unkeyed `remember { ... }` or in
  app-scoped or long-lived fields; derive them inline, or key the remembered value on the
  configuration or local it reads.
- Time formatting follows the live system locale and time zone: use `JavaTimeProvider()`'s defaults
  and pass explicit zone or locale values only when pinning them for tests or benchmarks.
  Activity or window APIs that must re-apply a setting on a configuration change use
  `ComponentActivity`'s `addOnConfigurationChangedListener` (or the equivalent callback); platform
  resource lookups through `Resources` read the current configuration.
- Android `AndroidView` factories and retained View objects are not recreated with a configuration
  change: key or update them so they do not keep stale configuration-derived values, and do not hold
  configuration-derived Views in long-lived fields.
- Test recomposition in place. On Android, wrap content in `DeviceConfigurationOverride` inside
  `runComposeUiTest` and assert the UI updates. On the desktop JVM host, Compose Multiplatform's
  skiko implementation of `DeviceConfigurationOverride` is unsupported, so override the relevant
  configuration locals with state-backed values or vary the harness scene, window size or viewport.

## App-lifetime services own their state and scope

A screen owns its presentation state, not long-lived work. A service that outlives a screen —
playback, sync, downloads, a connection — is `@SingleIn(AppScope::class)`, owns its own
`CoroutineScope`, and is injected into the ViewModels that observe it.

- Expose immutable state as `StateFlow` and one-shot effects as `SharedFlow`. A screen projects that
  state; it never keeps a second writable copy.
- Control methods are imperative entry points that dispatch onto the service scope. The screen
  sends intents and renders the result.
- Confine the mutable model to one dispatcher (`limitedParallelism(1)`) or a single actor; no locks.
  Blocking and platform work runs on an injected dispatcher, never Main.
- The service must run headless: no Compose, navigation, resources or Android types. A platform sink
  (audio output, foreground service, notification) sits behind a shared interface bound by the app.
- The app or service starts and stops it, not a screen's `onResume`; define what happens while no
  screen is attached. Failures are state or events, not exceptions thrown into the UI.

## Routes and URLs come from one pure codec

- Define each destination once as a shared type in a KMP module, with its route key in the
  feature's `:api`. Encode and decode it in one pure codec used by navigation, browser history and
  deep links; do not repeat route strings or a URL grammar per app. Build it on
  `:common:route-url`'s `RouteUrlCodec` and `DeepLinkParser`, keeping only the app's URL table,
  capability filter, tab canonicalisation and shell-target adapter app-side.
- A parameterized destination must have a screen/ViewModel identity that includes its arguments, or
  its own ViewModel store. Otherwise two different arguments share one ViewModel; test that pushing
  two values produces two states.
- Platform navigation is a seam: the shared shell decides the destination, and the app supplies the
  platform handler (Android Back, desktop keys and mouse back, browser `pushState`/`popstate`).

## User-visible text goes through one vocabulary

- Every user-visible string — screens, empty and error states, navigation labels, accessibility
  labels, and demo or repository content — is an app string id implementing SAGE's `SageStringId`,
  resolved through `StringProvider`. The app owns one exhaustive id → text table; feature modules
  emit ids and never literal English.
- The table may be split across per-area resource files, including Compose Multiplatform resources.
  What matters is one id type and one provider, not one file: do not keep a per-module vocabulary.
- Do not resolve platform resources in feature code. An Android app's only manifest string resource
  is the application label.
- A message that embeds a path, name or exception keeps its English in the resource with a `%1$s`
  placeholder; do not concatenate translated fragments.
- Icon-only controls take their accessibility label from the same table.
- ViewModels and other non-composable code take `StringProvider`; they cannot use
  `stringResource`/`R.string`.
- Repository diagnostics, exception messages and log lines are not UI text and may stay literals.
- The composition root installs the provider where the renderer suite can read it, and previews and
  screenshot fixtures use the same implementation so text cannot drift.
- Where a mechanical check exists, it flags a literal user-facing argument at the standard
  snackbar/event sink and names `file:line`; tests, previews and logs are excluded.

## Reuse existing SAGE UI components first

Use a SAGE UI component whenever one meets the need. Create a new one only when no existing
component does.

- Search SAGE's shared UI modules before writing a screen-local composable. An app-local wrapper is
  fine when it configures a SAGE component for that app's data; a replacement is not.
- If a new component is needed, it belongs in SAGE, not the requesting app. Keep it app-agnostic,
  with its README and tests, per "Use the sample as the reference".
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
- The screenshot module is never a runtime dependency of an app.

### Presenting screenshots for review

When an agent presents screenshot changes to the user, it presents the montages
(`golden | diff | new`) that `sage/scripts/paparazzi-diff.sh` writes to `build/paparazzi-review/`:

- Run it from the app root before recording or committing goldens. The baseline is `HEAD`, so
  committed changes rank as unchanged, and without `--keep` (including with `--no-record`) the run
  discards every uncommitted golden, even ones that predate it.
- Set `--top` above the number of goldens so every diverged screenshot gets a montage; the default
  covers only the worst five.
- A new golden has no montage and is deleted without `--keep`. Rerun with `--keep` and present the
  golden itself.
- Look at each montage, then give the user its absolute path, its AE% and whether the change is
  intended. Group screenshots that show the same change, and list every path in the group.
- If the script exits nonzero, report the failure and say the set is incomplete.
- Wait for the user's approval before committing re-recorded goldens.

## Verification is part of "done"

A green build, lint and unit-test run is necessary, not sufficient. A change is done when the gates
it touches have run on their target.

- `scripts/verify.sh` is SAGE's gate: it must print `OVERALL: PASS` before a change is done, and CI
  runs the same script. A gate that runs no tests is a failure, not a pass.

- A regression test must fail on the unfixed code. Revert the fix locally, confirm the test goes red,
  then keep it.
- Closed-set mappings get a table test that names every case; a typed intent mapped onto an existing
  action gets one test per branch.
- UI tests drive the real shell over a fake graph with seeded, deterministic data, and run the same
  specs on the JVM host and a device. Assert typed destinations and events, not generic text.
  Existing tests are the source of truth: never weaken or delete one to make a change pass.
- Fixtures never read the clock, network or dependency graph; a failure produces a screenshot and a
  semantics dump.
- A change to native or rendered output is verified by rendering the same corpus through both builds
  and diffing the result, not only by a build. An Android-only native leaf (see "Split a logical
  module …") has no host build; its device test is the proof, for the helper code it carries as well.
- A device, browser, WASM or release gate is done when it has run on that target. Record what ran and
  what a human must still run in the change description.

## Every Gradle module has a README

The module README is its orientation surface: what it contains, why a consumer would depend on it,
its plugin, targets and source sets, its dependencies and why, its public API, and what its tests
pin down.

- Add a README with every new module.
- Update it when the public API, dependencies, plugins or role change.
- Keep it orientation, not a changelog or a copy of the root README.

## Use the sample as the reference

- Point at `sage-sample` when you need an example of a screen, a repository seam, an app graph or a
  module split. It is the public reference implementation and is kept current with SAGE. Its
  `CODING_STANDARDS.md` holds the review-time rules, such as closed-set table tests,
  intent-to-action branch tests, and comments describing code rather than merge mechanics.
- Do not refer to any other SAGE app by name in source, comments, KDoc, module names, resource
  names or test names. A consumer must be able to build a clean app from SAGE plus the sample
  without reading a sibling app.
- Keep SAGE itself app-agnostic. If a pattern is genuinely reusable, add it to SAGE with its README
  and tests; otherwise keep it in the app or the sample. Do not name app-specific types or screens
  after the app they came from.

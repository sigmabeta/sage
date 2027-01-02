# SAGE modules

Every library module SAGE provides, with the Maven coordinates an app depends on. A module's own `README.md` documents its API.

## `common/` — pure JVM/Kotlin

| Module | Coordinates | Description |
|--------|-------------|-------------|
| `analytics` | `net.sigmabeta.sage:analytics` | Analytics event abstraction, with a logging `NoopAnalytics` (KMP) |
| `analytics-http` | `net.sigmabeta.sage:analytics-http` | `Analytics` reporter that sends OTLP/HTTP JSON logs to an OpenTelemetry collector, with a bounded on-disk queue, batching, backoff, consent and redaction (KMP) |
| `app-dirs` | `net.sigmabeta.sage:app-dirs` | Per-OS data and config directories for plain JVM code |
| `appcomm` | `net.sigmabeta.sage:appcomm` | App-wide communication bus (Moshi + KSP) |
| `appinfo` | `net.sigmabeta.sage:appinfo` | App version / build info, the version-kind classification (release, nightly, dev or other) and the development-build check, with an Android reader for the installed version and the packaged build info asset (KMP) |
| `atomic-files` | `net.sigmabeta.sage:atomic-files` | Atomic file writes for plain JVM code |
| `audio/gain` | `net.sigmabeta.sage:gain` | Keyed gain stages whose product is the target, an anti-click ramp and an output clamp for mono float, interleaved float and signed 16-bit PCM frames (KMP) |
| `audio/output-api` | `net.sigmabeta.sage:output-api` | Pull-based audio-output contract: render callback, output interface, open-time stream options, stream facts (added silence included) and the error listener (KMP, contract only) |
| `audio/output-fake` | `net.sigmabeta.sage:output-fake` | Deterministic audio output that tests pump by hand, with no clock and no I/O (KMP; add to test source sets) |
| `audio/output-native` | `net.sigmabeta.sage:output-native` | The Android output's native half: an Oboe stream fed from a lock-free ring buffer, built with CMake (Android only; packaging for `audio/output-real`, never an API) |
| `audio/output-real` | `net.sigmabeta.sage:output-real` | Audio output with a dedicated render thread: Oboe through a lock-free ring on Android, `javax.sound.sampled.SourceDataLine` on desktop (KMP; Android needs the NDK and CMake) |
| `audio/synth` | `net.sigmabeta.sage:synth` | Deterministic mono synth rendering: sine, square and seeded noise through a time-based envelope, mixed into a float buffer (KMP) |
| `cli` | `net.sigmabeta.sage:cli` | Schema-driven command-line parser: value, switch and repeatable flags with aliases, `--flag=value`, `--` passthrough, optional single-dash flags, removed-flag hints and typed usage problems (plain JVM) |
| `config` | `net.sigmabeta.sage:config` | TOML config loader mechanics for CLIs and services: typed dotted-key reads that refuse unknown keys, environment reads, `~` expansion, Go-style durations, `HH:MM` clock times, socket path limit and default paths (plain JVM, host-only) |
| `connectivity` | `net.sigmabeta.sage:connectivity` | Network connectivity state |
| `coroutines` | `net.sigmabeta.sage:coroutines` | Dispatcher sets, app-scope factory with a `SupervisorJob` |
| `coroutines-bindings` | `net.sigmabeta.sage:coroutines-bindings` | Opt-in Metro binding containers for dispatchers and the app scope |
| `crash` | `net.sigmabeta.sage:crash` | Crash reports kept on disk by an uncaught-exception handler on Android, desktop and server, and sent as Telemetry at the next launch; on Android 11+ native crashes and ANRs too (KMP; the handler and the files are JVM-family) |
| `debug` | `net.sigmabeta.sage:debug` | Debug-only utilities |
| `di` | `net.sigmabeta.sage:di` | DI marker / scope types |
| `events` | `net.sigmabeta.sage:events` | Event dispatcher |
| `freeform` | `net.sigmabeta.sage:freeform` | Freeform / loosely-typed utilities |
| `home-modules` | `net.sigmabeta.sage:home-modules` | Shared contract for modular Home screens: `HomeModule`, `HomeModuleSection`, `HomeSectionState`, `asSectionStates` state conversion, per-section rendering to list rows and section planning/report helpers (KMP, Compose-free) |
| `host` | `net.sigmabeta.sage:host` | Host plumbing for long-running services: single-instance lock beside a Unix socket, owner-only files and directories, two-stage SIGINT/SIGTERM handling (plain JVM, host-only) |
| `igdb` | `net.sigmabeta.sage:igdb` | IGDB game lookup over an injected Ktor `HttpClient` (Twitch token cache, rate limit, retries, fallback spellings, name matching and ranking, by name, id or slug) and the `[igdb]` credentials file: parser, masked credentials, blank template, okio load/write (KMP) |
| `images` | `net.sigmabeta.sage:images` | Image loading abstractions |
| `images-coil` | `net.sigmabeta.sage:images-coil` | The Coil-aware image module: seeded placeholder-bitmap generator, `generated://` fetcher, Hatchet-backed Coil logger, and the image loader for browser apps (JS) |
| `influx` | `net.sigmabeta.sage:influx` | InfluxDB 2 writing: point model, line-protocol encoder with Python-compatible float spelling, and a token-file JDK HTTP write transport whose failures never name the token or address (plain JVM, host-only) |
| `library-folders` | `net.sigmabeta.sage:library-folders` | The folders a user added to an app's library: a persisted list that refuses overlaps, and a streaming walk over their files with an app-supplied skip rule, which tells an unavailable folder from an empty one (KMP) |
| `library-scan` | `net.sigmabeta.sage:library-scan` | An app's own scan of its library as shared screens see it: the `LibraryScanner` interface, its status with the app's named counts, its events, and the two reduced to one progress state (KMP) |
| `library-screens` | `net.sigmabeta.sage:library-screens` | Shared library screens, Compose-free: folder picker, Manage Library and scan status as states and ViewModels, and the scan's Home module (KMP) |
| `list` | `net.sigmabeta.sage:list` | List model types and the `ListViewModel` base |
| `local-service` | `net.sigmabeta.sage:local-service` | Client half of a local service contract: Unix-socket or remote endpoint, API version header check, dial-failure and error-document helpers, Ktor request targeting, and a raw HTTP server-sent event stream with its frame parser (plain JVM, Android-safe) |
| `local-service-server` | `net.sigmabeta.sage:local-service-server` | Service half of `local-service`: a Ktor plugin that stamps the API version on every response, and server-sent event stream writers (plain JVM, server-only) |
| `logging` | `net.sigmabeta.sage:logging` | `Hatchet` logging abstraction |
| `nav` | `net.sigmabeta.sage:nav` | Navigation destination types |
| `notif` | `net.sigmabeta.sage:notif` | In-app notification manager persisted in `Storage`; title and category types are the app's |
| `pdf` | `net.sigmabeta.sage:pdf` | PDF config model types |
| `perf` | `net.sigmabeta.sage:perf` | Performance monitoring abstraction, with `PerfMeasurerImpl` and `NoopBackend` |
| `route-url` | `net.sigmabeta.sage:route-url` | Compose-free route ↔ URL codec and deep-link parser generic over the app's route: typed path/query arguments, URL syntax policies, capability filter and tab canonicalisation hooks |
| `search` | `net.sigmabeta.sage:search` | Search query pipeline: debounce, minimum length, superseded-search cancellation, settled-results history gate |
| `server-metrics` | `net.sigmabeta.sage:server-metrics` | Prometheus metrics for web apps: Ktor's Micrometer install (HTTP and JVM meters, an `app` tag, a percentile histogram), a typed counter/timer/gauge facade, and an exposition listener on its own engine (plain JVM) |
| `server-support` | `net.sigmabeta.sage:server-support` | Ktor server helpers for web apps: environment reader, loopback check, single-page static serving with caller-supplied asset rules, JSON 404 for unknown API paths (plain JVM) |
| `settings/general` | `net.sigmabeta.sage:general` | General settings model |
| `settings/environment` | `net.sigmabeta.sage:environment` | Environment/server settings |
| `storage/common` | `net.sigmabeta.sage:common` | Storage interface; desktop file, browser and DataStore backends |
| `telemetry` | `net.sigmabeta.sage:telemetry` | An app's Telemetry over `analytics-http`: Install id, Session, consent, a typed Event facade with app-supplied actions, the per-launch reporter, the screen recorder for a navigation shell, the readers of the build's endpoint, browser crashes, error-forwarding loggers and Metro bindings for Android, desktop, browser and server (KMP) |
| `time` | `net.sigmabeta.sage:time` | Injectable clock, duration and timestamp formatting (kotlinx-datetime) |
| `tui` | `net.sigmabeta.sage:tui` | Shared terminal UI: pure list/page/filter state and key mapping, menu/table/status screen builders, a raw-frame ANSI painter over Mordant, terminal string vocabulary and a picker helper (plain JVM) |
| `viewmodel-factory` | `net.sigmabeta.sage:viewmodel-factory` | Opt-in Metro binding container for the `MetroViewModelFactory` with plain, assisted and manually-assisted provider maps |
| `wakelocks` | `net.sigmabeta.sage:wakelocks` | Keeps the screen on for the screen that owns the lock, for 10 minutes at a time, with a snackbar when the time is up; the Activity window flag on Android, a no-op for the desktop (KMP) |
| `web-shell` | `net.sigmabeta.sage:web-shell` | Browser shell helpers, Compose-free: history bridge generic over the app's route (tagged state, ready and external-navigation guards, write-back suppression), Escape-key policy and listener, fullscreen session, splash removal; `window` and `document` adapters in `jsMain` |
| `ui/components` | `net.sigmabeta.sage:components` | Shared UI component model types |
| `ui/component-library` | `net.sigmabeta.sage:component-library` | Drop-in debug component gallery: a pure `ListModel` catalog, a reducer for its live controls, and a style host |
| `ui/composables` | `net.sigmabeta.sage:composables` | Shared Compose UI building blocks: `CollageLayout`, `LogView`, and the `ListModel` renderer suite |
| `ui/desktop-window` | `net.sigmabeta.sage:desktop-window` | Compose Desktop window helpers: persisted window size, Back key and mouse-button routing, window focus as a StateFlow and a lifecycle owner, closing the splash, the window icon from a resource, open-URL |
| `ui/icons-api` | `net.sigmabeta.sage:icons-api` | Icon-set API (Compose-free) |
| `ui/icons-real` | `net.sigmabeta.sage:icons-real` | Compose implementation of `icons-api` |
| `ui/image-viewer` | `net.sigmabeta.sage:image-viewer` | Full-display image viewer at exact scales: moving between images, panning, bars that a tap shows and hides, long images cut into bands, and browser fullscreen. Also a view that compares two versions of an image by flipping between them in place |
| `ui/keyboard-focus` | `net.sigmabeta.sage:keyboard-focus` | Arrow keys move focus directionally on every Compose target that lacks it (desktop, web); the keys of a page-turning pedal, for any screen |
| `ui/library-composables` | `net.sigmabeta.sage:library-composables` | What `library-screens` draws beyond the shared renderers: the scan card, and Android's request for file access |
| `ui/list-screens` | `net.sigmabeta.sage:list-screens` | Shared Compose list/screen scaffolds |
| `ui/nav-scaffold` | `net.sigmabeta.sage:nav-scaffold` | Shared app chrome (rail or bottom bar, top bar, snackbar host, content) that owns the window-inset and keyboard policy |
| `ui/page-paper` | `net.sigmabeta.sage:page-paper` | Document Pages on light, dark or gentle paper: colours and colour filter, a wrapper for the region decoder and its source, and a Coil transformation for thumbnails. Typeset Pages are recoloured as ink; scans have their own paper taken out first (Android and JVM) |
| `ui/page-strip` | `net.sigmabeta.sage:page-strip` | Horizontal page-strip viewer and pure layout/policy rules for where a Turn lands and which Page is focused. Can show Pages without their blank margins |
| `ui/perf-compose` | `net.sigmabeta.sage:perf-compose` | Compose performance instrumentation |
| `ui/search-screen` | `net.sigmabeta.sage:search-screen` | Shared Compose search screen and field: adaptive grid, pill field, theme-aware status-bar scrim |
| `ui/settings-screen` | `net.sigmabeta.sage:settings-screen` | Shared settings screen: standard theme, version and developer rows, an opt-in Privacy section with the Telemetry consent switch, and app-contributed sections, with a 640 dp row cap |
| `ui/string-resources` | `net.sigmabeta.sage:string-resources` | Compose Multiplatform resources loader for string tables: `loadStringTable` and `rememberStringProvider` |
| `ui/strings` | `net.sigmabeta.sage:strings` | String resource abstractions: `StringProvider`/`SageStringId`, map-backed provider, pure string-table loader and resource-key convention (Compose-free) |
| `ui/tab-shell` | `net.sigmabeta.sage:tab-shell` | Voyager tab shell on the navigation scaffold: per-tab stacks, tab-switch animation, tab re-entry, tabless screens, route reporting and browser-history/deep-link integration |
| `ui/theme` | `net.sigmabeta.sage:theme` | Multiplatform Material 3 theme wrapper: `SageTheme` / `SageThemeMenu` applying caller-supplied light/dark colour schemes and `Typography`, with system-following or fixed scheme selection |
| `ui/typography` | `net.sigmabeta.sage:typography` | Shared Material 3 type scale and builder: caller-supplied brand and plain fonts, a font scale, and an optional base `Typography` |
| `ui/viewer-controls` | `net.sigmabeta.sage:viewer-controls` | Full-screen document viewer controls over `ui/page-strip`: Turn buttons, app bars that hide by themselves and return on a tap, keeping the screen on, keys, the error page with Retry, and reading an ordered list of documents in one strip |
| `ui/voyager` | `net.sigmabeta.sage:voyager` | Voyager screen plumbing: a per-screen `ViewModelStore` (scoped to the hosting Activity (or Fragment) on Android), a shared store scoped to one screen (such as a stack's root) and the screen lifecycle effect |

## `android/` — Android library modules

| Module | Coordinates | Description |
|--------|-------------|-------------|
| `connectivity` | `net.sigmabeta.sage.android:connectivity` | Android connectivity implementation |
| `coroutines` | `net.sigmabeta.sage.android:coroutines` | Android coroutine dispatcher impl |
| `first-content` | `net.sigmabeta.sage.android:first-content` | Once-only `reportFullyDrawn` reporter for a `ComponentActivity`, behind an enabled flag |
| `logging` | `net.sigmabeta.sage.android:logging` | `AndroidHatchet` implementation |
| `resources` | `net.sigmabeta.sage.android:resources` | Android resource utilities |
| `ui/strings` | `net.sigmabeta.sage.android:strings` | Android string-resource implementation |
| `ui/themes` | `net.sigmabeta.sage.android:themes` | Android-only `SageMaterial` / `SageMaterialMenu` wrappers (delegating to `:common:ui:theme`), the launch theme `Theme.Sage.Starting` with its overridable background and icon, and `ThemedSystemBars`, which keeps system-bar icons and the window background on the app's theme |

## `testing/` — measurement tooling (JVM + Android, device script)

| Module | Coordinates | Description |
|--------|-------------|-------------|
| `perfbench-core` | `net.sigmabeta.sage:perfbench-core` | Performance result schema and report math (KMP). Checks: `./gradlew :testing:perfbench-core:check` |
| `perfbench` | — (no artifact) | `scripts/device-common.sh`, the shared engine behind an app's per-axis `device-<axis>.sh` wrappers: runs one axis on every attached device, or on one phone without Gradle, and keeps each device's result document. Checks: `./gradlew :testing:perfbench:check` |
| `perfbench-device` | `net.sigmabeta.sage:perfbench-device` | On-device library for an app's `com.android.test` benchmark module: wake/lock, settled launches, no-fling gestures with position checks, macrobenchmark measurement, result writing (KMP; pure logic host-tested). Checks: `./gradlew :testing:perfbench-device:check` |
| `screenshot-harness` | `net.sigmabeta.sage:screenshot-harness` | Android test support for Paparazzi screenshot modules: device matrix and width mapping, parameterized `ScreenshotTest` base class, `ListScreenPreview`/`ScreenPreview`, `@DevicePreviews`, `screenshotError()`, classpath Compose resource reader. Leaf screenshot modules only; never a runtime dependency. Checks: `./gradlew :testing:screenshot-harness:check` |
| `test-support` | `net.sigmabeta.sage:test-support` | Fakes of SAGE interfaces for unit tests: string provider, string-table coverage assertion, launch-background assertion (Android and JVM), analytics, `Telemetry` and its consent, a loopback Telemetry collector (Android and JVM), in-memory `Storage` with failure switches, library folder source, recording `Hatchet`, single-dispatcher `SageDispatchers`, main-dispatcher setup, `LCE` await helpers (KMP). Add it to test source sets only. Checks: `./gradlew :testing:test-support:check` |
| `uitest-harness` | `net.sigmabeta.sage:uitest-harness` | Run-time half of `sage.compose.uitest`: hosts an app's content on the desktop JVM or a device, writes a screenshot and semantics dump on failure, and has the app-independent verbs (KMP: Android + JVM). Add it to test source sets only. Checks: `./gradlew :testing:uitest-harness:check` |

## Test doubles

There are no separate fake modules. No-op defaults live with their contracts (`NoopAnalytics` in `common/analytics`, `NoopBackend` in `common/perf`), and test doubles for unit tests live in `testing/test-support`.

# `:common:ui:perf-compose`

> Composition-timing wrappers that log slow screens and components.

A pair of `@Composable` wrappers (`WithMeasurementScreen` / `WithMeasurementComponent`)
that `measureTime { content() }` and log the duration against warning and error thresholds,
plus the `LocalLogger` composition local that supplies the `Hatchet` they log through.
The logs stop at WARN, so a logger that forwards errors to Telemetry never turns a slow
composable into an `error` Event. This is a leaf UI-perf utility module, not an
`:api`/`:real` split.

## Contents

| File | What it is |
| --- | --- |
| `Logging.kt` | Everything in the module: `LocalLogger` (a `staticCompositionLocalOf<Hatchet>` defaulting to `BasicHatchet`), the `isPerfMeasurementEnabled` runtime toggle, the predefined `Duration` thresholds (`DURATION_THRESHOLD_*` for screen/component, device/preview), and the two `@Composable` measurement wrappers. |

`WithMeasurementScreen` always logs the measured duration (at INFO below the warning
threshold and at WARN from there on); `WithMeasurementComponent` stays quiet until the
warning threshold is crossed. Neither logs above WARN: crossing the error threshold is
said in the WARN message instead, so an app that provides a Telemetry logger sends no
`error` Event for a slow composable. Both short-circuit to a bare `content()` call when
`isPerfMeasurementEnabled` is `false` — the Android `Application` sets that flag to
`BuildConfig.DEBUG` at startup so release builds skip the measurement overhead
(JVM/desktop default it to `true`, so a desktop or web release that should stay quiet
turns it off too).

## Why depend on this module

Depend on `:common:ui:perf-compose` when a screen or reusable component needs
"why is this frame slow?" visibility during development without pulling in a profiler.
The thresholds and toggle are shared so every screen reports on the same scale. Provide
a real `Hatchet` via `LocalLogger` at the top of the tree (otherwise it falls back to
`BasicHatchet` printing to stdout).

## Using it

```kotlin
WithMeasurementScreen(
    title = "Library",
    warningThreshold = DURATION_THRESHOLD_WARNING_SCREEN_DEVICE,
    errorThreshold = DURATION_THRESHOLD_ERROR_SCREEN_DEVICE,
) {
    LibraryContent(state)
}

// Provide the app's logger once, near the root:
CompositionLocalProvider(LocalLogger provides appHatchet) { /* ... */ }
```

## Module facts

- **Plugin:** `sage.kmp` + `sage.kmp.js` + `sage.compose.kmp`
- **Targets:** Android + JVM; JS (Node) when built with `-Psage.js`
- **Source sets:** `commonMain`; `jvmTest` (mirrored to `androidDeviceTest`) pins that a slow screen or component sends no `error` Event through a real Telemetry logger
- **SAGE/module dependencies:** `:common:logging` (`api`); tests also use `:common:telemetry` and `:testing:test-support`

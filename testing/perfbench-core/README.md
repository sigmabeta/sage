# `:testing:perfbench-core`

> The shared performance-result contract: the result document schema and the report math that fills
> it. No device, no I/O, nothing that names an app.

Devices measure and write a `results-<axis>.json` document in this schema; anything on the host that
reads those documents reads them with the same types. The module is unit-tested without a phone. The
on-device script that collects the documents is in [`:testing:perfbench`](../perfbench/README.md).

## Contents

| Area | Types |
|---|---|
| Result document | `PerfResult` (+ optional `fixtureHash`, `provenance`), `PerfConfig`, `Axis` = `UiAxis` / `StartupAxis` / `GenericAxis` |
| Device identity | `DeviceFingerprint`, `DeviceEnvironment`, `deviceFingerprint(...)`, `romFromLineageVersion(...)` |
| Report math | `uiResult`, `startupResult`, `percentile`, `jankPercent`, `slowFramePercent`, `FRAME_BUDGET_60HZ_MS` |
| Artifacts / JSON | `axisResultFileName(axis)`, `RESULTS_FILE_NAME`, `PerfbenchJson`, `AxisSerializer` |

## What an app supplies

Nothing in SAGE names an app. Scenario ids (`"ui.home_scroll"`), trace section names and any extra
axes are plain strings in the app's own results.

- **Scenarios** are the `scenario` strings of each result entry.
- **Fixture hash** (`fixture_hash`, optional) names the data a run measured, so a reader can tell
  whether two runs did the same work. SAGE carries it without interpreting it. Leave it unset if the
  data is deterministic.
- **Provenance** (`provenance`, optional) is a free-form JSON object an app uses for its own facts
  (commits, build flags). SAGE never reads it; it round-trips untouched.
- **App-defined axes.** `ui` and `startup` are typed. Any other `class` is read as a `GenericAxis`
  holding the raw object, and written back unchanged, whatever it holds:

  ```json
  "audio": {
    "class": "audio",
    "primary_metric": { "label": "render wall median (s)", "field": "median", "id_field": "path" },
    "results": [ { "path": "a.nsf", "median": 1.2, "rtf": 30.0 }, { "path": "b.nsf", "error": "timed out" } ]
  }
  ```

## Machine identity

The `machine` object describes the phone a run measured:

| Field | Meaning |
|---|---|
| `manufacturer`, `model`, `abi` | From `Build`, as before. |
| `android_build` | `Build.FINGERPRINT`. On a custom ROM this can name the manufacturer's old Android version. |
| `android_release` | `Build.VERSION.RELEASE` (`ro.build.version.release`), e.g. `"17"`. Optional; left out when unset. |
| `rom` | The custom ROM and its version, e.g. `"LineageOS 24.0"` (no build date, build type or device). Optional; left out when no known ROM is found. |
| `thermal_status`, `app_version` | Thermal status at the start of the run and the measured app's `versionName`. |

`romFromLineageVersion` maps `ro.lineage.version` (e.g. `"24.0-20261221-NIGHTLY-guacamole"`) to
`"LineageOS 24.0"`; a missing or odd value means no known ROM (`null`).

## Compatibility

Documents written before `fixture_hash` and `provenance` existed read unchanged and are written back
byte for byte (both are left out of the file when unset). The same holds for `slow_frame_percent` and
`frame_budget_ms`: a document without them decodes with both `null` and is written back untouched.
`machine.android_release` and `machine.rom` follow the same rule: a document without them decodes
with both `null` and is written back untouched.

## Two frame figures, two questions

`UiResult` reports both `jank_percent` and `slow_frame_percent`, and they are not alternatives.
`jank_percent` comes from the platform's frame timeline (`frameOverrunMs`), so it is only available on
API 31 and up. `slow_frame_percent` is the share of frames whose CPU time exceeded one 60 Hz frame
(`frame_budget_ms` = 1000/60): CPU only, no GPU, no pipelining, and a fixed budget rather than the
display's deadline, so it can count a frame that still met its deadline and miss one that didn't —
but every API reports it. Read each over time on one phone; don't compare one against the other.

## Tests

`src/jvmTest`: report math, schema round-trips, app-defined axes, fixture hash and provenance, and the
pre-migration documents. From the SAGE root, the whole check for this module (tests, ktlint, detekt):

```sh
./gradlew :testing:perfbench-core:check
```

## Module facts

- **Plugin:** `sage.kmp` + `kotlin.serialization`; **Targets:** Android + JVM (no JS: nothing in the
  browser measures performance).
- **Source sets:** `commonMain` (the whole contract), `jvmTest`.
- **Dependencies:** `kotlinx-serialization-json` and `kotlinx-coroutines-core` (`api`); JUnit 4 in tests.
- **Catalog alias:** `libs.sage.testing.perfbenchCore`.

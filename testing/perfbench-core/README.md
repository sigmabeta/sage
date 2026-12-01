# `:testing:perfbench-core`

> The shared performance-result contract: result document schema, report math, comparison and
> baseline merging. No device, no I/O, nothing that names an app.

Devices measure and write a `results-<axis>.json` document; the host reads documents back and
produces a report, a recorded Baseline, or a refusal. This module is that whole contract, so it is
unit-tested without a phone. The CLI that exposes it is [`:testing:perfbench`](../perfbench/README.md).

## Contents

| Area | Types |
|---|---|
| Result document | `PerfResult` (+ optional `fixtureHash`, `provenance`), `PerfConfig`, `Axis` = `UiAxis` / `StartupAxis` / `GenericAxis` |
| Device identity | `DeviceFingerprint`, `DeviceEnvironment`, `deviceFingerprint(...)`, `baselineKey()` |
| Report math | `uiResult`, `startupResult`, `percentile`, `jankPercent` |
| Comparison | `compareRuns(baseline, current, threshold)`, `DiffOutcome`, `DiffRefusal`, `DiffReport`, `geometricMean` |
| Baselines | `medianBaseline(recordings)`, `BaselineOutcome`, `DEFAULT_RECORD_PASSES` (3) |
| Artifacts / JSON | `axisResultFileName(axis)`, `RESULTS_FILE_NAME`, `PerfbenchJson`, `AxisSerializer` |

## What an app supplies

Nothing in SAGE names an app. Scenario ids (`"ui.home_scroll"`), trace section names and any extra
axes are plain strings in the app's own results; SAGE pairs them by value.

- **Scenarios** are the `scenario` strings of each result entry. Two runs are comparable only if they
  measured the same set, across all axes.
- **Fixture hash** (`fixture_hash`, optional) names the data a run measured. `compareRuns` refuses
  when the hashes differ, **including when only one side has one**. Leave it unset if the data is
  deterministic.
- **Provenance** (`provenance`, optional) is a free-form JSON object an app uses for its own facts
  (commits, build flags). SAGE never reads it; it round-trips untouched.
- **App-defined axes.** `ui` and `startup` are typed. Any other `class` is read as a `GenericAxis`
  holding the raw object, and written back unchanged. To let such an axis be compared and baselined,
  declare its cost inside the axis object:

  ```json
  "audio": {
    "class": "audio",
    "primary_metric": { "label": "render wall median (s)", "field": "median", "id_field": "path" },
    "results": [ { "path": "a.nsf", "median": 1.2, "rtf": 30.0 } ]
  }
  ```

  Each `results` entry is keyed by its `id_field` string (default `scenario`) and costed by its
  numeric `field` (lower is better). An entry without a number (an errored render, say) is kept in
  the file and still counts toward the scenario set, but is not compared. An axis that declares no
  `primary_metric` is carried but takes no part in comparison.

## Comparison and Baselines

`compareRuns` pairs scenarios per axis and reports `baseline ÷ current` for each axis's primary
cost, plus a geometric mean per axis and overall; above 1 means the current run is better. The
report's `regressed` is true when the overall mean is below `threshold` (default
`DEFAULT_REGRESSION_THRESHOLD` = 0.95). It refuses (`DiffOutcome.Refused`) rather than print a
meaningless ratio: fixture hashes differ, scenario sets differ, or nothing was measured.

`medianBaseline` merges several recordings (`DEFAULT_RECORD_PASSES` = 3 is the usual count) into one
Baseline, keeping for each scenario the whole entry of the recording with the median primary metric
(the lower median for an even count). Baselines are kept per `DeviceFingerprint.baselineKey()`,
`<model>-<abi>`, so a phone is never judged against another model.

## Compatibility

Documents written before this module existed (sage-sample's `results-<axis>.json`, baselines and
diff reports) read unchanged and are written back byte for byte: `fixture_hash` and `provenance`
are left out of the file when unset. `PreMigrationDocumentsTest` proves this against real documents
from a Pixel 7 in `src/jvmTest/resources/premigration/`.

## Tests

`src/jvmTest`: report math, schema round-trips, comparison, baseline merging, fixture-hash
refusals (different, and on one side only), app-defined axes and provenance, and the pre-migration
documents. From the SAGE root, the whole check for this and the CLI module (tests, ktlint, detekt):

```sh
./gradlew :testing:perfbench-core:check :testing:perfbench:check
```

## Module facts

- **Plugin:** `sage.kmp` + `kotlin.serialization`; **Targets:** Android + JVM (no JS: nothing in the
  browser measures performance).
- **Source sets:** `commonMain` (the whole contract), `jvmTest`.
- **Dependencies:** `kotlinx-serialization-json` and `kotlinx-coroutines-core` (`api`); JUnit 4 in tests.
- **Catalog alias:** `libs.sage.testing.perfbenchCore`.

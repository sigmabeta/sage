# `:testing:perfbench`

> The host-side `perfbench` CLI: compare two result documents, record a Baseline, plus the shared on-device script an app's per-axis wrappers call. Built on
> [`:testing:perfbench-core`](../perfbench-core/README.md).

A measurement tool run through an explicit `run` task. Nothing here ships in an app.

## Running it from an app

An app that includes SAGE as a composite build runs it from the app root:

```sh
./gradlew :sage:testing:perfbench:run --args="diff --a <baseline.json> --b <current.json> --json"
```

Inside the SAGE repo it is `./gradlew :testing:perfbench:run --args="…"`. Gradle prints its own
noise on stderr; pass `-q` and read stdout.

## Commands

### `diff --a <baseline> --b <current> [--threshold <ratio>] [--json] [--out <report.json>] [--refusal-out <reason.txt>]`

Compares every axis of two runs. Ratio = baseline ÷ current over each axis's primary cost, so above 1
means B is better. The verdict is `regressed` when the overall geometric mean is below `--threshold`
(default 0.95). `--json` emits the report (`axes`, `geometric_mean`, `threshold`, `regressed`).

It **refuses** instead of printing a ratio when the runs are not comparable: scenario sets differ,
or fixture hashes differ (including one side having none). A refusal prints one prose line and **no
JSON**, and still exits 0 (Gradle would flatten any exit code to 1), so a caller treats "no JSON" as
"not comparable".

**Scripts read files, not stdout.** An app's build can print its own lines at configuration time even
under `-q`, ahead of the CLI's output. `--out` writes the JSON report to a file when the runs were
compared; `--refusal-out` writes the one-line refusal when they were not. Exactly one of the two is
written; stdout is unchanged. The device script uses these, so a noisy build cannot disable comparison.

```text
Refusing to compare: fixture hash differs (baseline has none, current abc123) — the runs were not measured over the same fixture
```

### `baseline --runs <a.json,b.json,...> --out <baseline.json> [--summary-out <summary.txt>]`

Merges one device's recordings (oldest first; the caller decides how many passes, default
`DEFAULT_RECORD_PASSES` = 3) into a Baseline: per scenario, the whole entry of the recording with
the median primary metric. Prints each scenario's spread. Refuses, writing nothing, if a recording
is unreadable or the recordings are not comparable with each other. `--summary-out` receives what
it prints (the summary, or the refusal) for scripts, for the same reason as `diff --out`.

## The on-device script: `scripts/device-common.sh`

The engine behind an app's `scripts/benchmark/device-<axis>.sh`. It runs one axis's instrumentation
test on every attached device, then compares each device's result with that device's local Baseline
(or records it). The app's wrapper is a few lines: set variables, source this file, call
`benchmark_device_main "$@"`.

```bash
#!/usr/bin/env bash
set -uo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"   # the APP root, from the wrapper's own location
AXIS="ui"
TEST_CLASS="com.example.app.benchmark.UiScrollBenchmark"
BENCHMARK_TASK=":benchmark:connectedBenchmarkAndroidTest"
ADDITIONAL_OUT="benchmark/build/outputs/connected_android_test_additional_output"
BASELINE_ENV_VAR="MY_APP_PERF_BASELINE"
source "$ROOT/sage/testing/perfbench/scripts/device-common.sh"
benchmark_device_main "$@"
```

| Variable | | Meaning |
|---|---|---|
| `ROOT` | required | App root (where `./gradlew` lives). Never derived from this script's location. |
| `AXIS` | required | Axis id; names `results-<axis>.json`, `diff-<axis>.json`, `build/perfbench-device/<axis>/`. |
| `TEST_CLASS` | required | Instrumentation test class that measures the axis. |
| `BENCHMARK_TASK` | required | Gradle task that runs it on all devices. |
| `ADDITIONAL_OUT` | required | Where AGP leaves the tests' additional output (absolute, or relative to `ROOT`). |
| `CLI_TASK` | optional | Gradle task running the CLI above. Default `:sage:testing:perfbench:run`. |
| `BASELINE_ENV_VAR` | optional | **Name** of the env var overriding the Baseline root. Default `SAGE_PERFBENCH_BASELINE`; the root defaults to `$ROOT/build/perfbench-baseline/device`. |
| `PRE_RUN_HOOK` | optional | A command run once per device before its first measurement: a function the wrapper defines, or an executable's path. A relative path, a bare file name included, is read from `ROOT`; a bare name that is not there is looked up on `PATH`. Unset by default; then nothing changes. See [A per-device setup hook](#a-per-device-setup-hook). |

A missing required variable, or a malformed one, exits 2 naming it, before adb or Gradle is touched.

```text
device-<axis>.sh [--record [--record-runs <n>]] [--threshold <ratio>] [--scenario <id>] [--iterations <n>]
```

**Exit codes:** 0 passed, or recorded, or a single Scenario measured · 1 failed or regressed · 2 usage ·
3 skipped (no device, one phone attached over two transports, or every device skipped by the setup hook; a flag, not a failure). A phone that
refuses to start (low battery, locked screen) is named with the benchmark's own reason and fails the
axis, but the other phones' documents and verdicts are kept.

**CLI output:** the script runs `diff`/`baseline` with `--out`/`--refusal-out`/`--summary-out` into a
scratch directory and reads those files; it never parses Gradle's stdout, which an app build may
pollute. A non-zero Gradle exit is "diff failed"; no report plus a reason is "cannot compare".

**Files:** `build/perfbench-device/<axis>/current/<device>/results-<axis>.json`, plus `diff-<axis>.json`
only when a comparison happened (a refused or failed comparison leaves none). Device label =
`<model>-<abi>` with characters outside `[A-Za-z0-9._-]` as `_`; Baselines live under
`<baseline root>/<label>/`.

### Instrumentation arguments (contract with the device library)

The script passes these as `-Pandroid.testInstrumentationRunnerArguments.<name>=<value>`, so the test
reads them from `InstrumentationRegistry.getArguments()`:

| Argument | When | Meaning |
|---|---|---|
| `class` | always | `TEST_CLASS` |
| `net.sigmabeta.sage.perfbench.iterations` | always, default `5` (`--iterations <n>`) | Measured iterations per Scenario |
| `net.sigmabeta.sage.perfbench.scenario` | only with `--scenario <id>` | Run just that Scenario id; absent = every Scenario of the axis |

A test class supports `--scenario` for both the ui and the startup axis by reading that one argument
and skipping Scenarios whose id differs, so no JUnit method filter is needed (Scenarios are usually
parameters or loop entries, not methods).

### A single Scenario

`--scenario <id>` (ids: `[A-Za-z0-9._-]+`) measures one Scenario for quick feedback. A Baseline holds
every Scenario, so comparing a one-Scenario run with it would be refused as drift; therefore a
single-Scenario run **never compares and never records**, and says so ("NOT compared with the
Baseline … untouched"). It writes only under `build/perfbench-device/<axis>/scenario-<id>/` (result,
log), leaving the Baseline, the last full run's `current/`, its `diff-<axis>.json` and its log as they
were. Exit 0 once every phone produced a document, 1 if one did not. It cannot be combined with `--record`.

### A per-device setup hook

Some axes need the phone prepared before anything is measured: a data set pushed onto it, an app
permission granted, a cache cleared. That setup belongs to the app, so the script only calls it.
Set `PRE_RUN_HOOK` in the wrapper:

```bash
# scripts/benchmark/device-audio.sh (the app's wrapper)
stage_dataset() {
  local serial="$1" axis="$2" label="$3" out_dir="$4"
  adb -s "$serial" shell rm -rf /sdcard/Download/dataset || return 1   # a failed push is this device's problem
  adb -s "$serial" push "$ROOT/benchmark/dataset/." /sdcard/Download/dataset/ >/dev/null || return 1
  echo "staged $label" >>"$out_dir/staging.log"
}
PRE_RUN_HOOK=stage_dataset
source "$ROOT/sage/testing/perfbench/scripts/device-common.sh"
benchmark_device_main "$@"
```

| | |
|---|---|
| **When** | Once per device per run (not once per `--record` pass; a `--scenario` run included), after the wake/lock commands and before Gradle starts. Never for `--help`, a usage error, no device, or a phone attached over two transports. |
| **Called as** | `"$PRE_RUN_HOOK" <serial> <axis> <label> <out-dir>`; the same four values are in `PERFBENCH_SERIAL`, `PERFBENCH_AXIS`, `PERFBENCH_DEVICE_LABEL`, `PERFBENCH_OUT_DIR`, and `ANDROID_SERIAL` is set so a bare `adb` addresses that phone. `<out-dir>` is `build/perfbench-device/<axis>/` (or its `scenario-<id>/`), created for the hook's own files. |
| **Environment** | stdin is `/dev/null` (a real `adb shell` would otherwise eat the device list); stdout and stderr are shown. It runs in a subshell: a function can use the wrapper's variables, but nothing it sets reaches the run. Devices are handled one at a time, in attach order. |
| **Exit 0** | The device is ready. |
| **Exit 3** | Skip this device: flagged, not a failure. The others are measured. If none is left, the run exits 3 and Gradle never starts. |
| **Any other exit** | Setup failed for this device. It is named in the output, and nothing is recorded, compared or written to `current/` for it. The other devices are measured, then the run exits 1. If none is left, Gradle never starts and the run exits 1. |

Gradle's test task fans out to every attached phone, so it still measures a device the hook failed or
skipped; the script throws that document away instead of keeping it. A result label is
`<model>-<abi>`, so when two phones of one model are attached and only one of them failed, their results
cannot be told apart and the label's results are kept.

A path that does not exist, or is not executable, exits 2 naming the variable before adb is touched.
With the variable unset the script behaves exactly as before (the golden transcripts below are
unchanged).

A corpus the app pushes this way is the app's to describe: record what was pushed in the result's
`fixture_hash`/`provenance`, and the diff refuses to compare runs over a different one.

### Tests

`scripts/test/device-script-test.sh` runs the script under `/bin/bash` against stub `adb` and
`gradlew` commands (`scripts/test/stubs/`) in a temp app root, with the real `jq` and fake serials.
`:testing:perfbench:deviceScriptTest` runs it and `check` depends on it:

```sh
./gradlew :testing:perfbench:check
```

Two kinds of check. **Golden:** the behaviour that predates this script (skip, duplicate transport,
first-run record, held, regressed, refused, failed diff, `--record` passes, refused merge, partial
results, failing benchmark task, usage errors; each also replayed with a stub build that prints noise
lines around the CLI output) must reproduce `scripts/test/golden/*.txt` exactly:
exit code, output, and the list of files left behind. Those were captured from the script's first version
on the same stubs. **Direct:** `--scenario`, `--iterations`, the wrapper variables and their
checks, and the setup hook (its order, arguments and environment, failure and skip handling, paths
with spaces, a stdin-reading `adb`, and that nothing runs for a refused run).

Regenerating goldens (only if a contract is changed on purpose): put the original
`device-common.sh` and `device-ui.sh` at `<dir>/scripts/benchmark/` and run
`LEGACY_DIR=<dir> /bin/bash scripts/test/device-script-test.sh`.

## Tests (CLI)

`src/test`: argument parsing for `diff` and `baseline`, the unreadable-result refusal. The
comparison and merge logic is tested in `:testing:perfbench-core`. Run both with:

```sh
./gradlew :testing:perfbench-core:check :testing:perfbench:check
```

## Module facts

- **Plugin:** `sage.jvm` + `kotlin.serialization`; **Target:** JVM; **Source set:** `src/main/java`.
- **Dependencies:** `:testing:perfbench-core`; JUnit 4 in tests.
- **Catalog alias:** `libs.sage.testing.perfbench`.

# `:testing:perfbench`

> The shared on-device benchmark script an app's per-axis wrappers call, and its tests. Results are
> written in the [`:testing:perfbench-core`](../perfbench-core/README.md) schema.

A measurement tool. Nothing here ships in an app, and the module has no Kotlin: it holds
`scripts/device-common.sh` and the Gradle task that tests it.

## The on-device script: `scripts/device-common.sh`

The engine behind an app's `scripts/benchmark/device-<axis>.sh`. It runs one axis's instrumentation
test once on every attached device, or on [one phone](#one-phone-at-a-time), and keeps each device's result document. It measures and reports;
it does not judge the numbers. The app's wrapper names only what is the app's: the axis and its test
class. Source this file and call `benchmark_device_main "$@"`.

### The minimal wrapper

<!-- minimal-wrapper:start -->
```bash
#!/usr/bin/env bash
set -uo pipefail
AXIS="ui"
TEST_CLASS="com.example.app.benchmark.UiScrollBenchmark"
source "${BASH_SOURCE[0]%/*}/../../sage/testing/perfbench/scripts/device-common.sh"
benchmark_device_main "$@"
```
<!-- minimal-wrapper:end -->

`ROOT`, `BENCHMARK_TASK` and `ADDITIONAL_OUT` default to what an app with SAGE at `<app>/sage` and
the benchmark module at `:benchmark` needs, so the wrapper does not repeat them. `ROOT` is the
superproject of the SAGE checkout this file lives in, i.e. four directories above this script's
directory (the app root when SAGE sits at `<app>/sage`); `BENCHMARK_TASK` is
`:benchmark:connectedBenchmarkAndroidTest`; `ADDITIONAL_OUT` is
`benchmark/build/outputs/connected_android_test_additional_output`.

The source line's shape is not cosmetic. A farm runner reads the wrapper as text and recognises
SAGE's harness by a line matching
`^[ \t]*(source|\.)[ \t]+["']?\S*sage/testing/perfbench/scripts/device-common\.sh`, so there must be
no whitespace between `source` and the `sage/…` path — hence `${BASH_SOURCE[0]%/*}` (the wrapper's
own directory, with no `dirname` call and so no space) rather than a path built with `$(cd … && pwd)`.
Keep the line, and keep the wrapper at `scripts/benchmark/device-<axis>.sh`, started by that path
(the app root's, or absolute): that is how the runner and `verify.sh` start it.

A wrapper that spells every variable out still works, and is what an app needs when SAGE lives
elsewhere or its benchmark module is not `:benchmark`:

```bash
#!/usr/bin/env bash
#
# device-ui.sh — run the on-device ui benchmark and report what it measured.
#
# The flow (devices, results, exit codes, options) is SAGE's shared device script. This wrapper
# only names what is the app's.
set -uo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"   # the APP root, from the wrapper's own location
AXIS="ui"
TEST_CLASS="com.example.app.benchmark.UiScrollBenchmark"
BENCHMARK_TASK=":benchmark:connectedBenchmarkAndroidTest"
ADDITIONAL_OUT="benchmark/build/outputs/connected_android_test_additional_output"
source "$ROOT/sage/testing/perfbench/scripts/device-common.sh"
benchmark_device_main "$@"
```

| Variable | | Meaning |
|---|---|---|
| `AXIS` | required | Axis id; names `results-<axis>.json` and `build/perfbench-device/<axis>/`. |
| `TEST_CLASS` | required | Instrumentation test class that measures the axis. |
| `ROOT` | optional | App root (where `./gradlew` lives). Default: the superproject of the SAGE checkout (`<app>/sage/…`). |
| `BENCHMARK_TASK` | optional | Gradle task that runs it on all devices. Default `:benchmark:connectedBenchmarkAndroidTest`. |
| `ADDITIONAL_OUT` | optional | Where AGP leaves the tests' additional output (absolute, or relative to `ROOT`). Default `benchmark/build/outputs/connected_android_test_additional_output`. |
| `PRE_RUN_HOOK` | optional | A command run once per device before its measurement: a function the wrapper defines, or an executable's path. A relative path, a bare file name included, is read from `ROOT`; a bare name that is not there is looked up on `PATH`. Unset by default; then nothing changes. See [A per-device setup hook](#a-per-device-setup-hook). |

A missing required variable, or a malformed one, exits 2 naming it, before adb or Gradle is touched.
Any other variable the wrapper sets is ignored.

```text
device-<axis>.sh [--scenario <id>] [--iterations <n>]                      every attached device
device-<axis>.sh --prepare                                                 build once for --serial
device-<axis>.sh --serial <serial> [--scenario <id>] [--iterations <n>]    one phone, without Gradle
```

**Output:** one line per device that produced a document, `    <label>  measured`, then a final line
(`✔ measured the <axis> axis on <n> device(s) — artifacts in …`, or a `flagged:` variant when the setup
hook skipped a device). A device with no document gets a `flag: <label>: no <axis> result — <reason>`
line instead. `<reason>` is the benchmark's own refusal (low battery, locked screen) or, when a test
failed instead, `<test name>: <first line of its failure>` from that device's JUnit XML under
`androidTest-results/` (next to the additional-output directory; the run clears it first). The verdict
says "charge and unlock the device(s) and re-run" only when a device had no known cause or a battery/lock
cause; otherwise it points at the flags.

**Exit codes:** 0 every ready device produced a result · 1 a device produced no result, or the setup hook
failed on one · 2 usage · 3 skipped (no device, one phone attached over two transports, or every device
skipped by the setup hook; a flag, not a failure). A phone that refuses to start (low battery, locked
screen) is named with the benchmark's own reason and fails the axis, but the other phones' documents and
`measured` lines are kept.

**Files:** `build/perfbench-device/<axis>/current/<device>/results-<axis>.json` and
`build/perfbench-device/<axis>/last-run.log`. Device label = `<model>-<abi>` with characters outside
`[A-Za-z0-9._-]` as `_`.

**Leftovers:** before measuring a phone (a plain run or `--serial`), the script wakes and unlocks
it, then clears what an interrupted earlier run left on that phone: a leftover macrobenchmark
wrapper script or trace recording is stopped, its trace server ended, and
`/data/misc/perfetto-traces/trace_output.pb` deleted. Only the benchmark's own files are touched;
the system `traced` services and unrelated traces are left alone. Both steps are best effort and
never fail the run: each is given up on after 20 seconds, and a phone that does not answer is named.
When it removed something it prints `==> Cleaned up leftovers on <label> (<serial>): …`.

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

`--scenario <id>` (ids: `[A-Za-z0-9._-]+`) measures one Scenario for quick feedback. It prints
`<label> measured scenario <id> → <path>` per device and writes only under
`build/perfbench-device/<axis>/scenario-<id>/` (result, log), leaving the last full run's `current/` and
its log as they were. Exit 0 once every phone produced a document, 1 if one did not.

### One phone at a time

A plain run is one Gradle task over every phone, so a fast phone waits for the slowest after every axis.
To let each phone move on by itself, build once and then measure each phone separately:

```sh
scripts/benchmark/device-ui.sh --prepare             # Gradle, no phone; once for all axes of the module
scripts/benchmark/device-ui.sh --serial PHONE_A &    # adb only; runs for different phones may overlap
scripts/benchmark/device-ui.sh --serial PHONE_B &
```

- **`--prepare`** writes the bundle to `build/perfbench-device/bundle/`: the app's APKs, the test APK and
  `bundle.json` (packages, runner, runner arguments, install options). It runs the
  `export<Variant>DeviceBundle` task that [`sage.android.benchmark`](../../docs/convention-plugins.md#the-device-bundle)
  adds beside `BENCHMARK_TASK`. A build that fails leaves no bundle. Prepare again after changing the code: `--serial` measures
  the bundle as it is. Don't run it while a `--serial` run is in progress: it replaces the bundle that run reads.
- **`--serial <serial>`** measures one phone from the bundle and ignores the others. It installs, launches and cleans up as
  AGP's connected task does. It writes only under `build/perfbench-device/<axis>/devices/<serial>/`, with characters
  outside `[A-Za-z0-9._-]` in the serial as `_` (and in `scenario-<id>/` there with `--scenario`):

| File | Content |
|---|---|
| `results-<axis>.json` | The phone's result document. |
| `run.log` | What the run did, each adb command and its output. |
| `instrumentation.txt` | The raw `am instrument -r` output. Pass or fail is read from it, never from adb's exit code. |
| `logcat.txt` | The main and crash logs while the tests ran. |
| `additional-output/` | Everything the tests wrote: traces, benchmark messages. |

The `measured` line, the reason for a missing result, the verdict and the exit codes are those of a plain run with only
that phone attached. A phone that isn't attached is exit 3. `--serial` with no bundle, or together with `--prepare`, is
exit 2 and names the fix. If the phone stops answering once its result is in, the script gives up on removing the apps
after 20 seconds and reports the result with a warning. The setup hook runs for that phone only, never for `--prepare`,
and gets the phone's folder as `<out-dir>`.

SIGTERM, SIGINT or SIGHUP stops the tests on the phone, removes both apps and ends the script's adb processes; the script
then dies of that signal. A setup hook that is running gets SIGTERM and may tidy up in that time. It all takes about 8
seconds at most, even when adb or the hook stalls. After such a stall, or a
kill it can't handle, the next `--serial` run for that phone removes what was left.

`device-common.sh` has the literal line `PERFBENCH_PER_DEVICE=1`, so a runner can tell from the text that both modes exist.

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
| **When** | Once per device per run (a `--scenario` run included), after the wake/lock commands and before Gradle starts. Never for `--help`, a usage error, no device, or a phone attached over two transports. With `--serial`, for that phone only; with `--prepare`, never. |
| **Called as** | `"$PRE_RUN_HOOK" <serial> <axis> <label> <out-dir>`; the same four values are in `PERFBENCH_SERIAL`, `PERFBENCH_AXIS`, `PERFBENCH_DEVICE_LABEL`, `PERFBENCH_OUT_DIR`, and `ANDROID_SERIAL` is set so a bare `adb` addresses that phone. `<out-dir>` is `build/perfbench-device/<axis>/` (or its `scenario-<id>/`; with `--serial`, the phone's own folder), created for the hook's own files. |
| **Environment** | stdin is `/dev/null` (a real `adb shell` would otherwise eat the device list); stdout and stderr are shown. It runs in a subshell: a function can use the wrapper's variables, but nothing it sets reaches the run. A plain run handles devices one at a time, in attach order. |
| **Overlap** | With `--serial`, hooks of different phones may run at the same time. A hook must not run Gradle or write a file another phone's hook uses; keep to `<out-dir>`. Work needed once, such as building or scanning a data set, belongs before the phones start. |
| **Exit 0** | The device is ready. |
| **Exit 3** | Skip this device: flagged, not a failure. The others are measured. If none is left, the run exits 3 and Gradle never starts. |
| **Any other exit** | Setup failed for this device. It is named in the output, and nothing is written to `current/` for it. The other devices are measured, then the run exits 1. If none is left, Gradle never starts and the run exits 1. |

Gradle's test task fans out to every attached phone, so it still measures a device the hook failed or
skipped; the script throws that document away instead of keeping it. A result label is
`<model>-<abi>`, so when two phones of one model are attached and only one of them failed, their results
cannot be told apart and the label's results are kept.

A path that does not exist, or is not executable, exits 2 naming the variable before adb is touched.
With the variable unset no hook runs and no extra adb call is made.

A corpus the app pushes this way is the app's to describe: record what was pushed in the result's
`fixture_hash`/`provenance`.

### Tests

`scripts/test/device-script-test.sh` runs the script under `/bin/bash` against stub `adb` and
`gradlew` commands (`scripts/test/stubs/`) in a temp app root, with the real `jq` and fake serials.
`:testing:perfbench:deviceScriptTest` runs it and `check` depends on it:

```sh
./gradlew :testing:perfbench:check
```

Two kinds of check. **Golden:** whole transcripts (exit code, output, and the list of files left
behind) must reproduce `scripts/test/golden/*.txt` exactly: no device, duplicate transport, two devices
measured, one device with no result, a failing benchmark task whose results are kept, and usage errors
(including options the script no longer takes). **Direct:** the one `measured`
line per device, `--scenario`, `--iterations`, the wrapper variables (including old ones that are now
ignored), the one-phone modes (the adb calls and their order, each kind of failure, two overlapping
phones, interrupts at each stage and with a stalled adb), the minimal wrapper the README documents (run as written, and checked against the farm
runner's source-line pattern), the defaults `ROOT`, `BENCHMARK_TASK` and `ADDITIONAL_OUT` fill in,
the setup hook (its order, arguments and environment, failure and skip handling, paths with
spaces, a stdin-reading `adb`, and that nothing runs for a refused run), a serial name with a
space, the rotation lock after a UI test's pending restore, and the leftover cleanup (leftover wrapper/recording/trace, a clean phone, a failing
cleanup, and `--serial` touching only its own phone).

Regenerating goldens (only if the output is changed on purpose): run
`UPDATE_GOLDEN=1 /bin/bash scripts/test/device-script-test.sh`, then review every changed file.

## Module facts

- **Plugin:** Gradle `base` (for `check`); no Kotlin sources.
- **Tasks:** `deviceScriptTest` (needs `bash` and `jq`), wired into `check`.

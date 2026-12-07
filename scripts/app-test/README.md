# `scripts/app-test/` — a shared harness for an app's script tests

An app's `verify.sh` is worth testing: it is the one command a developer runs, and it is easy to
break a flag, a skip or the task order without noticing. Every app used to write that test from
scratch — the same mktemp, the same throwaway `HOME`, the same counters, the same stub `gradlew`,
copied and drifting. This directory holds that scaffolding once. An app keeps only the assertions
that are about *its* `verify.sh`.

```bash
scripts/app-test/
  harness.sh        sourced by the app's test: setup, counters, assertions, goldens, scratch app
  stubs/gradlew     the stub ./gradlew every test uses
  harness-test.sh   this directory's own test
  README.md         this file
```

It runs under bash 3.2 (macOS's `/bin/bash`, the oldest the scripts support) and bash 5. Needs
`bash` and `git`.

## Writing a test

Keep the test next to the app's other script tests, as `scripts/tests/verify-test.sh` — that is the
name the repo's `shell-test` step looks for (`*/scripts/tests/*-test.sh`, `*/scripts/test/*-test.sh`).
It sources the harness through the SAGE submodule and ends with `app_test_summary`, whose exit status
is the test's:

```bash
#!/usr/bin/env bash
#
# verify-test.sh — tests for scripts/ci/verify.sh without a build, a device or a network.
#
set -uo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO="$(cd "$HERE/../.." && pwd)"
# shellcheck source=/dev/null
. "$REPO/sage/scripts/app-test/harness.sh"

app_test_init "$REPO"

# …cases…

app_test_summary
```

`app_test_init` makes a `mktemp` scratch directory and a throwaway `HOME` inside it, sets the git
identity and config so no commit can reach the developer's, and arranges for the directory to be
removed on exit. Every path a test writes below is inside it.

`app_test_summary` prints `<test-name>: <n> passed, <m> failed` and exits non-zero if anything failed.

### The API

| Function | What it does |
| --- | --- |
| `app_test_init <app-root>` | Scratch directory, throwaway `HOME`, cleanup trap, counters. Sets `APP_TEST_*` (see the header of `harness.sh`). |
| `app_test_summary [<label>]` | Print the counts and exit 0/1. The last line of a test. |
| `ok` / `bad <message>` | Count one pass / one failure (and print `FAIL: <message>`). |
| `assert_eq <what> <expected> <actual>` | Strings are equal. |
| `assert_ne <what> <unexpected> <actual>` | Strings differ. |
| `assert_contains <what> <haystack> <needle>` | `<haystack>` contains `<needle>`. |
| `assert_not_contains <what> <haystack> <needle>` | It does not. |
| `assert_rc <what> <expected> <actual>` | Exit codes are equal (says "expected exit N, got M"). |
| `assert_file <what> <path>` / `assert_no_file <what> <path>` | A path exists / does not. |
| `assert_golden <name> [<text>]` | Compare `<text>` (default: the whole last run) with `golden/<name>.txt`. |
| `app_test_capture` | The whole last run as one text: exit code, stdout, stderr, `summary.txt`, file list. |
| `app_test_normalise` | The filter goldens go through; redefine it, starting from `app_test_normalise_default` (timings, dates, the scratch path), to add your own. |
| `app_test_new_app <name> [--sage-copy\|--no-sage]` | A scratch app root with the wrapper, `sage`, the stub `./gradlew` and a git repository. |
| `app_test_stub <path> [<rc-variable>]` | A stub task script at `<path>`: logs its arguments, exits with `$<rc-variable>` (default `STUB_RC`). |
| `app_test_path_prepend <dir>` | Put `<dir>` first on `PATH`, for a stub command. |
| `app_test_run [NAME=value …] -- <args…>` | Run the app's wrapper from the app root; sets `RC`, `OUT`, `ERR`, `CALLS`. |
| `app_test_run_in <app-root> [NAME=value …] -- <args…>` | The same in another app root (e.g. a `--no-sage` one). |

`app_test_run` passes any leading `NAME=value` words as environment for that run only, so a test can
say `app_test_run STUB_DEVICE_RC=3 -- device` and the next run is back to normal. `OUT`, `ERR` and
`CALLS` are the run's stdout, stderr and what ran — the stub task scripts' log plus the stub
`./gradlew`'s, emptied after each run:

### The scratch app

`app_test_new_app <name>` builds a throwaway app root around a copy of *your* wrapper
(`APP_TEST_VERIFY`, default `scripts/ci/verify.sh`, below the app root) and gives it:

- `sage` — a symlink to the real SAGE checkout, so `verify.sh` sources the real
  `scripts/verify-lib.sh`; `--sage-copy` copies just the library in (for an app whose test carries
  a copy of it) and `--no-sage` leaves it out, for the "submodule not initialised" case;
- `./gradlew` — a copy of `stubs/gradlew`;
- a git repository with everything committed and `build/`, `calls.log`, `*.log` and `sage` ignored,
  so the runner's warnings about the working tree stay quiet and deterministic.

It sets `APP` (the app root — a run's working directory), `APP_TEST_CASE` (the case directory),
`APP_TEST_CALLS` (where the stubs log) and `STUB_DIR` (a directory outside the app for the stubs'
logs). Call it once per case; the case name is the directory name, so a golden can key on it.

Task scripts your wrapper runs are stubs:

```bash
app_test_stub scripts/ci/strings.sh                    # exits with $STUB_RC (unset = 0)
app_test_stub scripts/benchmark/device-ui.sh STUB_DEVICE_RC
app_test_run STUB_DEVICE_RC=3 -- device-ui              # …so this run reports SKIP
```

The stub records `<name> <args>` in `APP_TEST_CALLS`, which a run surfaces as `CALLS` — together
with what the stub `./gradlew` recorded:

```bash
assert_contains "the lint task ran" "$CALLS" "gradlew lintCheck"
```

A stub that needs to leave files behind is a few lines of your own; write it into `$APP` and commit
it (`git -C "$APP" commit -qam stub`) so the tree stays clean.

### Stub `gradlew`

`stubs/gradlew` copies into the app root as `./gradlew`. It records its arguments in
`$STUB_DIR/gradle.log` and exits with a status the test chooses:

| Variable | Effect |
| --- | --- |
| `STUB_GRADLE_RC` | Exit with this status. Unset: decide from `STUB_FAIL` / `STUB_SKIP`. |
| `STUB_FAIL` | Task names (words) that exit 1. |
| `STUB_SKIP` | Task names that exit 3 — an opt-in task's "no device". |
| `STUB_OUTPUTS` | Files a build would leave, created relative to the working directory (so the wrapper has something to collect). |
| `STUB_REPORTS=1` | Shorthand for SAGE's sample module output: a report, JUnit XML, a Paparazzi diff and the submodule's own report. |
| `STUB_KILL_PARENT=1` | Kill the script under test midway, as a crashed build would. |
| `STUB_ADDITIONAL_OUT` | A task whose name contains `connected` writes AGP-shaped benchmark results (see the file). |

### Goldens

A golden is the whole run — exit code, stdout, stderr, `summary.txt`, file list — with the noise
normalised, which catches output changes an assertion would miss:

```bash
app_test_run --
assert_golden passing
```

`golden/<name>.txt` is expected output; a missing golden fails the test. `APP_TEST_UPDATE_GOLDEN=1`
rewrites it instead, and is **off by default**:

```bash
APP_TEST_UPDATE_GOLDEN=1 /bin/bash scripts/tests/verify-test.sh   # then review the diff
```

Define `app_test_normalise` to normalise more, e.g. a per-case path so one golden serves several
cases — start from the default, so the timings and dates stay out:

```bash
app_test_normalise() { app_test_normalise_default | sed -E "s#$APP_TEST_CASE#<CASE>#g"; }
```

Use assertions for the things that matter and goldens for the whole picture; a golden alone tells you
*that* something changed, an assertion tells you *what*.

## A worked example

An app whose wrapper keeps four tasks — a script, a Gradle lint, an opt-in Gradle web build and an
opt-in device script:

<!-- example-wrapper:start -->
```bash
#!/usr/bin/env bash
#
# verify.sh — run the verification tasks, summarise and collect the artifacts.
#
# Usage:
#   scripts/ci/verify.sh                 # run everything
#   scripts/ci/verify.sh lint            # run only the named task(s)
#   scripts/ci/verify.sh --web           # also run the slow web build
#
set -uo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
if [ ! -f "$ROOT/sage/scripts/verify-lib.sh" ]; then
  echo "error: the SAGE submodule is not initialised (sage/scripts/verify-lib.sh is missing)." >&2
  echo "       run: git submodule update --init --recursive" >&2
  exit 2
fi
# shellcheck source=/dev/null
. "$ROOT/sage/scripts/verify-lib.sh"

VERIFY_ROOT="$ROOT"
VERIFY_TASKS=(
  "strings|shell|scripts/ci/strings.sh"
  "lint|gradle|lintCheck"
  "web|gradle|webBuild"
  "device|shell|scripts/ci/device.sh"
)
VERIFY_OPT_IN="web device"     # only when named or enabled by a flag
VERIFY_HEAVY="web"             # left out by --skip-apps
VERIFY_FLAGS=("--web|web")     # --web enables the opt-in task `web`

verify_main "$@"
```
<!-- example-wrapper:end -->

and its test — the task list, a flag, a skip and a failing task:

<!-- example-test:start -->
```bash
#!/usr/bin/env bash
#
# verify-test.sh — tests for scripts/ci/verify.sh without a build, a device or a network.
#
set -uo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO="$(cd "$HERE/../.." && pwd)"
# shellcheck source=/dev/null
. "$REPO/sage/scripts/app-test/harness.sh"

app_test_init "$REPO"
APP_TEST_VERIFY="scripts/ci/verify.sh"     # this app's wrapper, below the app root
app_test_new_app run
app_test_stub scripts/ci/strings.sh
app_test_stub scripts/ci/device.sh STUB_DEVICE_RC

# the task list
app_test_run -- --list
assert_rc "--list exits 0" 0 "$RC"
assert_eq "--list names every task, in order" "strings lint web device" "$(echo $OUT)"

# a flag: --web enables the opt-in web build, which a plain run leaves out
app_test_run --
assert_not_contains "a plain run leaves the web build out" "$CALLS" "webBuild"
app_test_run -- --web
assert_contains "--web runs the opt-in web build" "$CALLS" "gradlew webBuild"

# a skip: the device script exits 3, which an opt-in task reports as SKIP, not a failure
app_test_run STUB_DEVICE_RC=3 -- device
assert_rc "no device does not fail the run" 0 "$RC"
assert_contains "…and is reported as SKIP" "$OUT" "SKIP"

# a failing task: the run fails, the summary says so, the other tasks still ran
app_test_run STUB_GRADLE_RC=1 -- strings lint
assert_rc "a failing task fails the run" 1 "$RC"
assert_contains "…and is reported as FAIL" "$OUT" "FAIL"
assert_contains "…in the summary" "$(cat "$APP/build/verification/summary.txt")" "OVERALL: FAIL"
assert_contains "…after the other tasks ran" "$CALLS" "strings"

app_test_summary
```
<!-- example-test:end -->

`harness-test.sh` extracts those two blocks and runs them, so the example here is a test that really
passes rather than prose.

## The harness's own test

```bash
/bin/bash scripts/app-test/harness-test.sh
```

It checks the assertions and the golden compare (including that update mode is off unless asked),
the stub `gradlew`, the scratch app, and then runs the worked example above against a scratch app
that sources the real `scripts/verify-lib.sh`.

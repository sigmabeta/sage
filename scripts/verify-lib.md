# `scripts/verify-lib.sh`

The runner behind an app's `verify.sh`: the script a developer runs to get the same pass/fail picture
CI will give, in one command, with every artifact collected into one folder. The app keeps its task
table and its artifact hooks; the library does the rest.

It is **sourced**, never executed. It runs under bash 3.2 (macOS's `/bin/bash`) and bash 5.

## What the library does

- Parses the common options: `--list`, `--skip-apps`, `--rerun` (alias `--rerun-tasks`), `-h`/`--help`,
  plus the flags and options the app declares. Anything else starting with `-` exits 2; bare words
  select tasks by name.
- Selects tasks (all of them, minus opt-in ones, minus heavy ones under `--skip-apps`, or only those
  named) and runs them **in order, independently**: a failing task never stops the others.
- Exit status of a task: `0` PASS; `3` is SKIP (a flag, never a failure — no device, no toolchain) **only
  for tasks listed in `VERIFY_OPT_IN`**; anything else, including `3` from any other task, is FAIL, so a
  mandatory check cannot be masked as a skip. The run exits 1 if any task failed, 2 on a usage error, 0 otherwise.
- Warns, without failing, when the run may not match what CI will see: uncommitted or untracked
  changes, and a SAGE submodule that is uninitialised, modified, at a commit no remote branch contains,
  or behind its pinned branch.
- Names the failing tests under a failed task's `FAIL` line and repeats them in `summary.txt` (see
  below). Passing runs print no extra lines.
- Collates `build/reports` and JUnit XML from every module, calls the app's hook for the rest, and
  writes `summary.txt` (task table, `OVERALL: PASS|FAIL`, warnings, failures, artifact list). A device
  task registered with `verify_device_tasks` has its results collected and described without a hook.
- **Guards the output folder** (see below) before wiping it.

## A wrapper

```bash
#!/usr/bin/env bash
#
# verify.sh — run the verification tasks CI runs, summarise, and collect the artifacts.
# (This leading comment block is what `--help` prints.)
#
# Usage:
#   scripts/ci/verify.sh                    # run everything
#   scripts/ci/verify.sh static-analysis    # run only the named task(s)
#   scripts/ci/verify.sh --skip-apps        # leave out the heavy builds
#
set -uo pipefail

# …the pre-source check from the next section goes here, and sets ROOT…

VERIFY_ROOT="$ROOT"
VERIFY_GRADLE_FLAGS=(--build-cache --configuration-cache --console=plain)
VERIFY_TASKS=(
  "static-analysis|gradle|ktlintCheck detekt androidApiCheck --continue"   # androidApiCheck: see docs/convention-plugins.md
  "unit-test|gradle|jvmTest --continue"
  "screenshot|gradle|verifyPaparazziDebug --continue"
  "apk|gradle|:apps:android:assembleRelease"
  "web|shell|scripts/ci/web.sh"
)
VERIFY_OPT_IN="web"                       # runs only when named or enabled by a flag
VERIFY_HEAVY="apk web"                    # left out by --skip-apps
VERIFY_FLAGS=("--web|web")                # --web enables the opt-in task `web`

verify_collect() {                        # optional; see Hooks
  if verify_ran screenshot; then verify_collect_tree build/paparazzi paparazzi; fi
}
verify_describe() {                       # optional
  verify_desc paparazzi "screenshot diff/failure images (per module)"
}

verify_main "$@"
```

Set the variables **after** sourcing: the library sets defaults when it is sourced.

### Variables

| Variable | Default | Meaning |
| --- | --- | --- |
| `VERIFY_ROOT` | none (required) | App root; `verify_main` changes into it. |
| `VERIFY_SUBMODULE` | `sage` | Path of the SAGE submodule: checked for warnings and pruned from artifact sweeps. `""` for none. |
| `VERIFY_GRADLE` | `./gradlew` | Gradle command. |
| `VERIFY_GRADLE_FLAGS` | `--build-cache --console=plain` | Appended to every `gradle` task (`--rerun-tasks` is added by `--rerun`). |
| `VERIFY_TASKS` | empty | `"name\|kind\|command"` entries, in run order. |
| `VERIFY_OPT_IN` | empty | Names that run only when named, or enabled by a flag/hook and not narrowed by an explicit filter. |
| `VERIFY_HEAVY` | empty | Names that `--skip-apps` leaves out, opt-in or not. |
| `VERIFY_FLAGS` | empty | `"--flag\|task"`: the flag enables an opt-in task. |
| `VERIFY_OUT` (environment) | `build/verification` | Output folder; wiped on every run. |

Task kinds: `gradle` runs `$VERIFY_GRADLE <command> $VERIFY_GRADLE_FLAGS`; `shell` runs the command
line; `fn` runs a function the wrapper defines (use it for a task that is several steps and reports one
result — return the first non-zero status). `shell` and `fn` tasks run in a **subshell**: an `exit` or `cd`
inside one ends or moves only that task, and variables it sets are not visible afterwards. Output goes to
`<out>/logs/<name>.log`.

### Hooks (all optional functions in the wrapper)

- `verify_option "$@"` — handle an option the library does not know. Return 0 if handled, after
  setting `VERIFY_CONSUMED` to the number of arguments used (default 1); non-zero if it is not yours.
  Call `verify_enable <task>` to select an opt-in task. Use it for options that take a value.
- `verify_validate` — after selection; return non-zero (after printing why) to stop with exit 2.
  `verify_is_selected <task>` tells whether a task will run.
- `verify_collect` — after the generic sweeps: copy task-specific artifacts into `$VERIFY_OUT_DIR`.
  Collect only what a task that ran this time produced (`verify_ran <task>`), so a partial run does not
  surface stale files. `verify_collect_tree <path-below-module> <dest>` copies every
  `<module>/<path>` directory, keyed by module path, skipping the submodule and the output folder.
- `verify_describe` — print one `verify_desc <dir> <text>` line per artifact folder for `summary.txt`.
- `verify_warn <text>` — add a warning of your own at any point before the run starts.

## Failing tests

When a task fails, the run prints under its `FAIL` line (and repeats in a `Failures:` section of
`summary.txt`) one line per failing test from the JUnit XML (`*/build/test-results/*/TEST-*.xml`) that
was **written during that step** — files from an earlier step or run are ignored. A line names the
module, the test class, the test name and the first line of its `<failure>`/`<error>` message:

```
──▶ unit             ./gradlew test --continue
    FAIL in 2s (see build/verification/logs/unit.log)
      app  com.example.FooTest > explodes: expected 1 but got 2
```

If the step has no failing test in freshly written XML (a compile or lint failure, a shell check, a
crashed test JVM), a log excerpt is printed instead, after
`no failing test in JUnit XML; excerpt from the log:`. When the log has a `* What went wrong:` line,
the first such block is shown — from that line up to `* Try:` or `* Exception is:` (those marker
lines excluded) — preceded by up to 3 Kotlin compiler error lines (`e: `). Otherwise the last
non-empty lines of the log are shown. At most 10 failing tests are named (the last line says how many
were left out), each message is cut at 160 characters, and at most 10 log lines are shown, each cut
at 160 characters. Log lines containing `OVERALL:` are dropped so the run's own `OVERALL:` line is
the only one. Passing output, exit codes and the `OVERALL:` line are unchanged.

## Device tasks

Every app's on-device benchmark tasks have the same shape: one per axis, opt-in, a row that runs the
app's `scripts/benchmark/device-<axis>.sh`, results under `build/perfbench-device/<axis>/current`,
and one line in the summary. `verify_device_tasks` declares all of it:

```bash
VERIFY_TASKS=( … )                       # the app's other tasks
VERIFY_FLAGS=("--device-ui|device-ui")   # the flags stay the app's
verify_device_tasks ui startup
```

That adds `"device-<axis>|shell|scripts/benchmark/device-<axis>.sh"` for each axis and marks it
opt-in — in `VERIFY_OPT_IN`, and in a registry that keeps it opt-in even if the app assigns that
variable again afterwards. When such a task ran, `verify_main` copies
`build/perfbench-device/<axis>/current` into `<out>/device-<axis>/` and prints its `verify_desc`
line, so the app needs no `verify_collect` or `verify_describe` entry for its device axes.

| Variable | Default | Meaning |
| --- | --- | --- |
| `VERIFY_DEVICE_KIND` | `shell` | Task kind of each device row (`shell` or `fn`). |
| `VERIFY_DEVICE_COMMAND` | `scripts/benchmark/device-%s.sh` | Command of each row; `%s` is the axis. |

An app whose wrapper takes an argument — a corpus to push, say — uses an `fn` row and keeps its
option and validation hooks:

```bash
VERIFY_DEVICE_KIND=fn
VERIFY_DEVICE_COMMAND='verify_device %s'
verify_device_tasks audio ui
verify_device() { "scripts/benchmark/device-$1.sh" "$(corpus_for "$1")"; }
# verify_option: --device-<axis> <corpus> … verify_enable "device-$axis"; VERIFY_CONSUMED=2
# verify_validate: a selected device task with no corpus stops the run
```

The option composes with the rest: it takes its argument through `verify_option`, and a device task
it enables still counts as opt-in, so a default run leaves it out. Call `verify_device_tasks` after
assigning `VERIFY_TASKS` (it appends rows) and do not list the same axes there too.

`verify_collect_device <axis>…` is that collection step on its own: it copies the current results of
each axis whose task ran this time. `verify_main` calls it for the registered axes, so an app needs it
only for an axis it did not register.

## The pre-source check

The library lives in the SAGE submodule. On a fresh clone without `--recurse-submodules` the file is
missing, so a bare `source` fails with a "No such file" line and then every later call is a "command
not found" — and the submodule warnings that would have explained it are in the file that did not
load. The wrapper therefore needs a few lines **before** sourcing, which say what is wrong and how to
fix it:

<!-- precheck:start -->
```bash
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
if [ ! -f "$ROOT/sage/scripts/verify-lib.sh" ]; then
  echo "error: the SAGE submodule is not initialised (sage/scripts/verify-lib.sh is missing)." >&2
  echo "       run: git submodule update --init --recursive" >&2
  exit 2
fi
# shellcheck source=/dev/null
. "$ROOT/sage/scripts/verify-lib.sh"
```
<!-- precheck:end -->

Adjust the `../..` to the wrapper's depth (`scripts/ci/verify.sh` is two levels below the root) and
`sage` to the submodule's path. `scripts/tests/verify-lib-test.sh` runs this exact text, taken from
this file.

## The output-folder guard

`verify_main` wipes the output folder, so `verify_guard_out` first resolves it (`verify_resolve_path`:
relative, `.`/`..`, trailing and repeated slashes, symlinks, and a tail that does not exist yet) and
applies two layers. The path that is wiped is the **resolved** one, passed as `rm -rf -- <path>`; a
`VERIFY_OUT` starting with `-` is read as a directory name.

**Always refused** (exit 2; nothing unlocks these, a marker included):

- the filesystem root, `$HOME`, the app root and `<root>/build`;
- any **ancestor** of the app root or of `$HOME`;
- a path that cannot be resolved (a symlink loop);
- anything that is, *by identity* (`-ef`: same device and inode), one of those — so a different
  spelling of the same directory, such as `/users/x` for `/Users/x` or `<root>/Build` on a
  case-insensitive filesystem (the macOS default), is refused too, not just a different string.

**Wiped only if disposable.** Otherwise a mistyped path would delete someone's files. The folder is
wiped only if it

1. does not exist, or
2. is an empty directory, or
3. is the default `<root>/build/verification` (judged where it resolves to: if it is a symlink to some
   other place, this rule does not apply to that place), or
4. is recognisably an earlier run's output: it holds the marker file `.verify-lib-output`, which the
   runner writes the moment it creates the folder (so a run that dies midway is still recognised), or a
   `summary.txt` whose first line starts with `Verification summary` (folders made by the older scripts).

An existing non-directory is refused. A refusal says why and how to proceed: remove the folder yourself,
or choose another `VERIFY_OUT`.

The resolution is plain bash plus `readlink`: `realpath -m` and `readlink -f` do not exist on macOS, and
comparing the raw string lets `./`, `build/`, `x/..` and a symlink to the repo through.

## Tests

```bash
/bin/bash scripts/tests/verify-lib-test.sh
```

Needs `bash` and `git`. It writes wrappers like the one above into a throwaway app root with a stub
`./gradlew`, a stub `rm` first on `PATH`, and a throwaway `HOME`: nothing outside the temporary
directory is ever deleted, and a missing guard shows up as a recorded `rm` call rather than damage.
`golden/` holds the expected output of whole runs with times and dates normalised;
`UPDATE_GOLDEN=1` rewrites them, and the diff is what to review. `VERIFY_LIB_UNDER_TEST=<file>` runs the
same checks against another copy of the library, which is how to confirm they catch a broken guard.
The checks also cover naming failing tests from freshly written JUnit XML, falling back to the log
tail, ignoring stale XML, and the test and message caps.

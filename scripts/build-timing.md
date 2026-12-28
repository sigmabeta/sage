# `scripts/build-timing.sh`

Times an app's full Gradle build and prints one machine-readable result line. The script never edits
the app's files; its temporary files are removed when it exits.

## Usage

```bash
scripts/dev/build-timing.sh [options] <gradle task>...
# or directly:
sage/scripts/build-timing.sh [options] <gradle task>...
```

The app is found the same way as the other scripts in this folder: the checkout containing the
current directory, or the superproject when run from inside the app's `sage/` submodule. `--repo`
acts on that checkout instead. In SAGE's own checkout it acts on SAGE and leaves `sage_commit` out.

| Option | Default | Meaning |
|---|---|---|
| `--repo <dir>` | the app's checkout | Checkout to time. |
| `--discard <N>` | `2` | Warm-up passes per timing that are kept but not used for the median. |
| `--record <N>` | `5` | Recorded passes per timing; must be at least 1. |
| `-h`, `--help` | | Print usage and exit. |

A missing task, an unknown option, a non-number count or `--record 0` is a usage error: the message
goes to stderr, nothing is built and the exit status is 2.

## What each pass does

1. One untimed build, online and with the build cache allowed:
   `./gradlew <tasks> --console=plain`. Its output is streamed as it runs. A small init script on
   this build reports the Gradle version and the JDK version that really ran it to a temporary
   file.
2. `full`: `discard + record` passes of
   `./gradlew <tasks> --console=plain --rerun-tasks --no-build-cache --offline`. Each pass writes
   its output to a temporary log. One progress line per pass names the timing, the pass number and
   its seconds, for example `full pass 3/7: 15.2s`. If a pass fails, the log's tail is printed to
   stderr.

The result line is always the last line on stdout, on success and on failure:

```text
BUILD_TIMING {"schema":1,...}
```

Exit status is 0 on success, 1 when a build fails, 2 on a usage error, and 130 or 143 when
interrupted by SIGINT or SIGTERM. On a signal the running build is stopped, temporary files are
removed and a failed result with reason `interrupted` is printed.

## Result JSON

The line is `BUILD_TIMING ` followed by one JSON object:

| Field | Type | Meaning |
|---|---|---|
| `schema` | number | `1`. Adding a timing, a reading or a top-level key later does not change it; changing a meaning does. |
| `status` | string | `ok` or `failed`. |
| `reason` | string | Only when `status` is `failed`: one short line saying why, such as `untimed build failed`, `full pass 3 failed` or `interrupted`. |
| `started_at` | string | When the run started, in UTC: `YYYY-MM-DDTHH:MM:SSZ`. |
| `seconds` | number | Whole run time in seconds. |
| `tasks` | array of strings | The Gradle task arguments, in order. |
| `discard` | number | Warm-up passes per timing. |
| `record` | number | Recorded passes per timing. |
| `app_commit` | string | The app checkout's HEAD commit. |
| `sage_commit` | string | The app's `sage/` submodule HEAD commit. Left out when run on SAGE's own checkout. |
| `versions` | object | Tool and host versions, below. Left out when none are known. |
| `timings` | object | Only when `status` is `ok`. One entry per timing, below. |
| `readings` | object | Flat object of reading name to number. Absent when there are no readings; the `full` timing alone emits none. |

`versions` holds strings, each left out when it cannot be found:

| Key | Where it comes from |
|---|---|
| `gradle` | The Gradle version that ran the build. |
| `kotlin` | `kotlin` in SAGE's `gradle/libs.versions.toml` version catalog. |
| `agp` | `androidGradlePlugin` in the same catalog. |
| `jdk` | The JDK version of the Gradle daemon that ran the build. |
| `os` | `PRETTY_NAME` from `/etc/os-release`, or `sw_vers` product name and version on macOS. |
| `kernel` | `uname -r`. |

Each entry in `timings` is an object with `median` and `passes`. `passes` holds every pass in
order, including the discarded warm-up passes. `median` is the median of the recorded passes: the
middle one for an odd count, the average of the two middle ones for an even count. Numbers are
plain decimals with a dot, whatever the locale.

A failed result has `"status":"failed"` and `"reason"`, no `timings` key, and everything else that
is known by then. A value that cannot be found out is left out, never null, zero, empty or
guessed.

## Tests

`/bin/bash scripts/tests/build-timing-test.sh` tests the script with a fake Gradle wrapper and a
throwaway git app with a real `sage/` submodule.

# `scripts/build-timing.sh`

Times an app's Gradle build and prints one machine-readable result line. It times the full build,
configuration, and optionally incremental rebuilds after editing an app file and a SAGE file. The
incremental timings always put the edited file back; temporary files are removed when the script exits.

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
| `--app-file <path>` | none | Source file for the `incremental_app` timing, resolved against the app's root. Without it, that timing is left out. |
| `--sage-file <path>` | none | Source file for the `incremental_sage` timing, resolved against the app's root. Without it, that timing is left out. |
| `-h`, `--help` | | Print usage and exit. |

A missing task, an unknown option, a non-number count or `--record 0` is a usage error: the message
goes to stderr, nothing is built and the exit status is 2. Each file given with `--app-file` or
`--sage-file` is checked before the first build; an empty path, a missing file, something that is not
a regular file, a file that is not writable, or a path outside the app is a usage error.

## What each pass does

1. One untimed build, online and with the build cache allowed:
   `./gradlew <tasks> --console=plain`. Its output is streamed as it runs. A small init script on
   this build reports the Gradle version and the JDK version that really ran it to a temporary
   file.
2. `full`: `discard + record` passes of
   `./gradlew <tasks> --console=plain --rerun-tasks --no-build-cache --offline`.
3. `configuration`: `discard + record` passes of
   `./gradlew <tasks> --console=plain --dry-run --no-configuration-cache --offline --no-build-cache`.
4. `incremental_app`, when `--app-file` is given: one untimed offline build to settle the tree, then
   `discard + record` passes of
   `./gradlew <tasks> --console=plain --no-build-cache --offline`. Before each pass the script appends
   a new public top-level function with a unique name to the file; later passes keep the earlier
   functions, so every pass sees a different and larger edit. The file is restored after the timing.
5. `incremental_sage`, when `--sage-file` is given: the same as `incremental_app`, on its own file.
   It settles on and edits the restored file after `incremental_app` has put its file back.

The `full` and incremental passes use the configuration cache when the app enables it. The untimed
build and the first passes fill it, so a recorded `full` pass normally excludes configuration, which
the `configuration` timing measures by itself.

Gradle runs in the caller's own locale: `LC_ALL` is passed on as it was, set or unset. Only the script
itself uses the C locale. Gradle's standard input is empty.

On sage-sample, both incremental timings take only about 2 seconds, so small changes in them are
hard to see.

Before the untimed build the script reads the 1-minute CPU load average. During the recorded `full`
passes only, it samples the CPU temperature and clock: first about 0.5 seconds into the pass, then
every 5 seconds. A pass shorter than 0.5 seconds gives no sample. `BUILD_TIMING_SAMPLE_INTERVAL` sets
another number of seconds between samples; it is meant for tests. A small background sampler takes the
samples and is stopped at the end of the pass, and when the script ends for any reason. Its samples are
averaged for the result.

Each timed pass writes its output to a temporary log. One progress line per pass names the timing,
the pass number and its seconds, for example `full pass 3/7: 15.2s`. The settling builds are not
timed and print no progress line. If a pass fails, the log's tail is printed to stderr. A pass whose
time cannot be read fails too, with a reason such as `full pass 3 gave no time`.

Each incremental timing keeps a backup of its file before the first edit. The file is restored byte
for byte, with its mode, after the timing, on a failed build, and on a signal, even when it arrives
while Gradle runs or between the backup and the edit. An uncommitted change already in the file is
kept. The script never uses `git checkout` to restore a file.

If the file cannot be restored, the run fails, and the message on stderr names the backup, which is
kept in the temporary directory. If the backup itself is gone, for example because a cleaner emptied
`/tmp`, the script leaves the file as it is, with the added functions, and says so. SIGKILL and power loss cannot be caught: they can leave the added
functions in the file, the temporary directory behind, and Gradle running. The backup is then
`backup.<timing>` in `sage-build-timing.*` under `$TMPDIR` (or `/tmp`).

The result line is always the last line on stdout, on success and on failure, and always starts on a
new line:

```text
BUILD_TIMING {"schema":1,...}
```

Exit status is 0 on success and 2 on a usage error. It is 1 when the run fails for any other reason:
a failed build, a pass without a time, no executable `gradlew`, no temporary directory, or a file that
cannot be backed up, edited or restored. It is also 1 when a progress line can't be written, which ends
the run at once, and when every build passed but the result line could not be written, for example
because stdout is closed.

SIGHUP, SIGINT, SIGQUIT, SIGPIPE, SIGALRM, SIGTERM, SIGUSR1 and SIGUSR2 give 128 plus the signal's
number, such as 130 for SIGINT or 143 for SIGTERM. The numbers of SIGUSR1 and SIGUSR2 differ between
macOS and Linux. On a signal the script stops the Gradle client, which makes the daemon cancel the
build. The daemon itself stays, as after any Gradle build. The edited file is restored, temporary files
are removed and a failed result with reason `interrupted` is printed.

A pipe that closes while the script prints progress gives 141 (SIGPIPE), or 1 if the caller ignores
SIGPIPE, as some CI runners do. Any signal the caller ignores stays ignored, such as SIGHUP under
`nohup`: it does not end the run.

## Result JSON

The line is `BUILD_TIMING ` followed by one JSON object:

| Field | Type | Meaning |
|---|---|---|
| `schema` | number | `1`. Adding a timing, a reading or a top-level key later does not change it; changing a meaning does. |
| `status` | string | `ok` or `failed`. |
| `reason` | string | Only when `status` is `failed`: one short line saying why, such as `untimed build failed`, `full pass 3 failed`, `incremental_app pass 3 failed` or `interrupted`. |
| `started_at` | string | When the run started, in UTC: `YYYY-MM-DDTHH:MM:SSZ`. |
| `seconds` | number | Whole run time in seconds. |
| `tasks` | array of strings | The Gradle task arguments, in order. |
| `discard` | number | Warm-up passes per timing. |
| `record` | number | Recorded passes per timing. |
| `app_commit` | string | The app checkout's HEAD commit. |
| `sage_commit` | string | The app's `sage/` submodule HEAD commit. Left out when run on SAGE's own checkout, or when the submodule is not initialised. |
| `versions` | object | Tool and host versions, below. Left out when none are known. |
| `timings` | object | Only when `status` is `ok`. One entry per timing that ran, in order: `full`, `configuration`, `incremental_app`, `incremental_sage`. The incremental entries are left out when their option is not given. |
| `readings` | object | Flat object of reading name to number, below. Absent when there are no readings. A failed run keeps any readings it has. |

`versions` holds strings, each left out when it cannot be found:

| Key | Where it comes from |
|---|---|
| `gradle` | The Gradle version that ran the build. |
| `kotlin` | `kotlin` in SAGE's `gradle/libs.versions.toml` version catalog. |
| `agp` | `androidGradlePlugin` in the same catalog. |
| `jdk` | The JDK version of the Gradle daemon that ran the build. |
| `os` | `PRETTY_NAME` from `/etc/os-release`, or `sw_vers` product name and version on macOS. |
| `kernel` | `uname -r`. |

`readings` holds these numbers, each left out when the machine does not give it:

| Key | Meaning | Linux | macOS |
|---|---|---|---|
| `cpu_load_before` | 1-minute load average before the first build. May be 0. | `/proc/loadavg`. | `sysctl -n vm.loadavg`. |
| `cpu_temperature_c` | Mean CPU package temperature in degrees Celsius during the recorded `full` passes. | The CPU package sensor under `/sys/class/hwmon`, or an `x86_pkg_temp` thermal zone. | Not read. |
| `cpu_clock_mhz` | Mean CPU clock in MHz during the recorded `full` passes. | The mean over all CPUs of `cpufreq/scaling_cur_freq`. | Not read. |

On Linux the temperature comes from an hwmon sensor whose driver is `k10temp` (`Tdie`, then `Tctl`),
`coretemp` (`Package id 0`) or `zenpower` (as `k10temp`). A `k10temp` or `zenpower` sensor without any
labels gives its first usable input. If none is usable, an `x86_pkg_temp` thermal zone is used.
GPU, NVMe and board sensors are never used. macOS is not read for temperature or clock: `powermetrics`
needs root, and `hw.cpufrequency` is missing on Apple silicon and is the nominal rather than the
current clock on Intel.

A missing, unreadable, empty or non-numeric value is left out, as is an impossible one: a clock of
zero or below, a temperature of zero or below or above 150 degrees, or a negative load. A load
average may truly be 0. A reading problem never fails the run.

Each entry in `timings` is an object with `median` and `passes`. `passes` holds every pass in
order, including the discarded warm-up passes. `median` is the median of the recorded passes: the
middle one for an odd count, the average of the two middle ones for an even count. Numbers are
plain decimals with a dot, whatever the locale.

A failed result has `"status":"failed"` and `"reason"`, no `timings` key, and everything else that
is known by then. A value that cannot be found out is left out, never null, zero, empty or
guessed.

## Recommended files for sage-sample

For sage-sample, use:

- App: `--app-file core/models/api/src/commonMain/kotlin/net/sigmabeta/sage/sample/models/ContentDetail.kt`
- SAGE: `--sage-file sage/common/ui/strings/src/commonMain/kotlin/net/sigmabeta/sage/ui/MapStringProvider.kt`

The SAGE file is in `:sage:common:ui:strings`, a long-lived UI foundation module that both
`:apps:android` and `:apps:jvm` compile. In an `incremental-build-impact.sh` scan of `:apps:android`
over shared SAGE modules, a probe function added there recompiled 27 modules and 30 compile tasks,
more than any other long-lived module that also compiles for `:apps:jvm`.

The scan's rows for the candidates that compile for both apps:

| Module | Recompiled modules | Compile tasks | Churn | Pain |
|---|---|---|---|---|
| `:sage:common:ui:strings` | 27 | 30 | 11 | 297 |
| `:sage:common:list` | 21 | 23 | 26 | 546 |
| `:sage:common:ui:components` | 21 | 23 | 21 | 441 |
| `:sage:common:ui:composables` | 11 | 11 | 125 | 1375 |

## Tests

`/bin/bash scripts/tests/build-timing-test.sh` tests the script with a fake Gradle wrapper and a
throwaway git app with a real `sage/` submodule. It covers the configuration timing, order and flags
of every call, incremental edits and restoration, failed passes, signals during and around an edit,
signals the caller ignores, a closed stdout and a broken pipe, the moments between starting a job and
noting its pid, usage errors, left-out timings, the CPU readings, their Linux sensors and macOS
handling, sampling phases, and the sampler's exit. It needs `perl`, to undo ignored signals.

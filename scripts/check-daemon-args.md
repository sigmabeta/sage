# `scripts/check-daemon-args.sh`

Gradle and the Kotlin compiler reuse a running daemon only when its JVM arguments match. Every SAGE app
therefore sets the same two lines in its root `gradle.properties`, and SAGE's root `gradle.properties`
is their single source of truth:

```properties
org.gradle.jvmargs=-Xmx4g -XX:MaxMetaspaceSize=1g -XX:+UseParallelGC
kotlin.daemon.jvmargs=-Xmx4g -XX:+UseParallelGC
```

When an app sets different args, builds of different repos on one machine never share a daemon and each
starts its own. Matching args are necessary but not sufficient for reuse: daemon reuse also needs the
same Gradle version and the same daemon JDK. This script fails when an app drifts from SAGE's values or
passes an override on the command line.

## What it checks

1. **Matching property values.** It reads `org.gradle.jvmargs` and `kotlin.daemon.jvmargs` from SAGE's
   `gradle.properties` and from `<root>/gradle.properties`. Java-properties style: `#` and `!` comment
   lines are ignored, spaces around `=` or `:` are allowed, the last occurrence wins, and trailing
   whitespace is trimmed. Only `key=value` / `key:value` lines are parsed: `key value` whitespace
   separators and `\` line continuations are not supported, so write each line as `key=value`. It fails
   when either key is missing in SAGE's file, or missing or different in the root's file. Each failure
   names the file, the key, the found value and the expected value, and says to copy the line from SAGE's
   `gradle.properties`.
2. **No command-line overrides.** In the tracked files of `<root>` (`git ls-files`), it greps build and
   CI files — `*.sh`, `*.bash`, `*.yml`, `*.yaml`, `*.kts`, `*.kt`, `*.gradle`, `Makefile`, `*.py` — for
   `-D`/`-P` (with or without a space after the flag) or `--system-prop`/`--project-prop` for
   `org.gradle.jvmargs`, `kotlin.daemon.jvmargs` or `kotlin.daemon.jvm.options`, and for the Gradle DSL
   `kotlinDaemonJvmArgs` / `kotlinDaemonJvmArguments`, printing `path:line: text` per hit. It skips the
   SAGE submodule path and its own files. A `org.gradle.jvmargs=` line written into a TestKit fixture's
   `gradle.properties` (or a `.kt` string) is not a command-line flag and does not match. A root that is
   not a git repository skips this scan with a note.

Exit 0 means clean (one `daemon args: OK (…)` line), 1 means drift or a command-line override was found,
and 2 is a usage error.

## Running it

```sh
sage/scripts/check-daemon-args.sh
```

It checks the git checkout's top level by default (falling back to the current directory outside a git
repository); pass `<root>` for another checkout and `--sage <dir>` to name the authoritative SAGE
checkout explicitly. `--sage` defaults to `<root>/sage` when that holds a `gradle.properties`, otherwise
to the SAGE checkout the script lives in, so the check works both from an app and inside SAGE itself.

An app using `verify-lib` adds a row to its `scripts/ci/verify.sh` task table:

```bash
VERIFY_TASKS=(
  "daemon-args|shell|sage/scripts/check-daemon-args.sh"
  # … the app's other tasks
)
```

A gate that does not use `verify-lib` calls `sage/scripts/check-daemon-args.sh` directly.

## Changing the values

Change the two lines only in SAGE's root `gradle.properties`. Apps copy them verbatim on the next SAGE
bump; until an app copies the new lines, this check flags it. A single job that needs a larger heap
lowers its concurrency instead of passing a `-D`/`-P` override on the command line, because an override
changes the daemon's args and defeats reuse.

## Tests

`scripts/tests/check-daemon-args-test.sh` builds throwaway directories and git repositories in a temp
dir, covering a matching app, missing and different values, property parsing, each tracked
command-line/DSL override form, the ignored SAGE submodule path, TestKit-style fixture lines, a non-git
root, running from a subdirectory and inside SAGE itself, usage errors and `--help`. It needs no build,
device or network and runs under bash 3.2 (macOS) and bash 5.

```sh
/bin/bash scripts/tests/check-daemon-args-test.sh
```

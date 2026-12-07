# `scripts/check-user-facing-strings.sh`

The mechanical half of a SAGE convention: a user-facing string comes from a string resource, resolved
through the app's `StringProvider`, never from a Kotlin literal. Whether a particular string is
user-facing is a human judgement; this script only fails on the shapes that are certainly wrong.

It knows the SAGE events that carry user text, and the argument that carries it:

| Event | User-facing argument |
|---|---|
| `SageEvent.ShowSnackbar` | `message` (the first argument) |
| `SageEvent.UpdateTitle` | `title` (the first argument) and `subtitle` |
| `SageEvent.ShowSnackbar.SnackbarActionDetails` | `clickActionLabel` |

In each, the argument must not be a string literal — not `"Saved"`, not an interpolated template
`"Saved $name"`, not a raw string `"""Saved"""`, and not a literal that starts on a line after the
call. It must be an expression, such as `stringProvider.getString(AppStringId.SAVED)` or a variable
already resolved from one. `source = "..."` and the other arguments are not text a user reads, so
they are left alone, and so is `SageEvent.ScreenOnTimerEnded(reason = ...)` (a diagnostic log) and the
navigation events (`destination` is a route).

Output is one `file:line: Call(...) — message` per violation, sorted by path then line. Exit 0 is
clean, 1 is a violation, 2 is a usage error or a directory outside a git repository.

## What it scans

The app root is the top of the checkout containing the current directory, the same rule
`paparazzi-diff.sh` uses, so the script runs from anywhere inside the app. It reads tracked files plus
untracked-not-ignored files, so a new file is caught before it is committed.

Scanned: Kotlin files in a main source set — any path containing `/src/main/`, `/src/commonMain/`,
`/src/androidMain/`, `/src/jvmMain/`, `/src/jsMain/`, `/src/nativeMain/`, `/src/wasmJsMain/` or
`/src/jvmSharedMain/`, at the repository root or nested in a module.

Skipped: the top-level `sage/` (SAGE vendored as a submodule, which has its own checks), `build/`,
test source sets (`src/commonTest`, `src/test`, `src/*Test`), and screenshot/Paparazzi code and
previews (`screenshot/`, `preview/`, `*Preview*.kt`).

The match is textual and conservative: a commented-out `// ShowSnackbar("...")` is skipped (full-line
comments only), Material's lower-case `showSnackbar(...)` never matches, a `)` inside the message
does not end the call, and anything the scanner cannot read as a literal passes. A call's arguments
are read across line breaks until its parentheses balance, so a multiline call is inspected in full.

## Running it

```sh
sage/scripts/check-user-facing-strings.sh
```

Options:

| Option | Effect |
|---|---|
| `--include <glob>` | Scan files matching this shell glob instead of the defaults. Repeatable. |
| `--exclude <glob>` | Also skip files matching this shell glob. Repeatable. |
| `--string-id-type <name>` | The app's string-id type, named in the hint, e.g. `AppStringId`. |
| `--list-files` | Print the files that would be scanned, then exit 0. |
| `-h`, `--help` | Print the usage. |

A glob is matched against the path as written and with a leading `/`, so `*/src/main/*.kt` covers
both `src/main/A.kt` and `module/src/main/A.kt`, while `sage/*` anchors at the repository root.

`CHECK_USER_FACING_STRINGS_INCLUDE` and `CHECK_USER_FACING_STRINGS_EXCLUDE` hold newline-separated
globs with the same meaning. They are read only when no `--include` / no `--exclude` is given, which
helps a CI job that cannot spell a long option list.

## From CI

SAGE's reusable static-analysis workflow takes a `pre-script` input: a bash snippet run after the
setup steps and before Gradle. It runs in the app's checkout, where SAGE is the `sage/` submodule, so
the app passes the script path and its own string-id type:

```yaml
jobs:
  static-analysis:
    permissions:
      contents: read
    uses: <owner>/sage/.github/workflows/static-analysis.yml@v4
    with:
      tasks: ktlintCheck detekt
      pre-script: sage/scripts/check-user-facing-strings.sh --string-id-type AppStringId
    secrets:
      cache-user: ${{ secrets.<your secret> }}
      cache-password: ${{ secrets.<your secret> }}
```

For an app whose string-id type is `ChipboxStringId`, the line is:

```yaml
pre-script: sage/scripts/check-user-facing-strings.sh --string-id-type ChipboxStringId
```

A workflow that already has a `pre-script` block adds the line to it; the input is one script, and
`bash -e` stops at the first command that fails, so the check can sit alongside the app's other
pre-Gradle checks.

The app also gets the same result locally by adding it to its own `scripts/verify.sh` as a
shell-test, or by calling it from the app's `verify.sh` task table. SAGE runs it on its own sources
in the `shell-test` step, through `scripts/tests/check-user-facing-strings-test.sh`.

## Tests

`scripts/tests/check-user-facing-strings-test.sh` builds a throwaway git repository with one file per
shape the check must get right, and asserts the exact findings. It needs no build, device or network,
and runs under bash 3.2 (macOS) and bash 5.

```sh
/bin/bash scripts/tests/check-user-facing-strings-test.sh
```

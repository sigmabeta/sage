# SAGE's scripts for apps

An app that includes SAGE as the submodule `sage` gets its developer scripts from here. Every app
exposes them at the same paths, keeps its own defaults in one config file, and carries no hand-written
wrapper around them.

## The app-facing scripts

| Script | What it does |
|---|---|
| `check-daemon-args.sh [--sage <dir>] [<root>]` | Fails when the app's daemon JVM args drift from SAGE's `gradle.properties`, or when a tracked build/CI file passes one on the command line. See [Daemon JVM args](../docs/consuming-sage.md#daemon-jvm-args). |
| `check-user-facing-strings.sh` | Fails when a user-facing SAGE event is given a string literal. |
| `paparazzi-diff.sh [--repo <dir>] [--keep] [--no-record] [--top N] [task]` | Re-renders the Paparazzi goldens, ranks the screenshots that changed by how many pixels differ, writes `golden \| diff \| new` montages to `build/paparazzi-review/`, and restores the goldens. See [Presenting screenshots for review](../CODING_STANDARDS.md#presenting-screenshots-for-review). |
| `worktree-add.sh <name> [base-ref]` | A build-ready linked worktree: copies `local.properties`, and populates each submodule as a reference clone of the main checkout's. |
| `worktree-rm.sh [--force] <path>...` | Removes linked worktrees, including ones that contain a submodule, after checking that no work would be lost. |
| `check-worktree-hygiene.sh [dir]` | Pre-merge checks: the shared stash, a dirty tree, the submodule pins, stray directories in linked worktrees. |
| `release/cut-release.sh [--remote <name>] [--source <ref>] [--push] [--adopt-existing-release] <X.Y.Z>` | Cuts one release: a commit on `release` whose tree is the source tree, with a `Source-Commit` trailer, and a strict `X.Y.Z` tag on that commit. See [Releasing](../docs/releasing.md). |
| `incremental-build-impact.sh [--repo <dir>] [--app …] [--task …] […]` | For each module an app compiles, how many compile tasks one ABI change to it re-runs. |
| `verify-lib.sh` | Sourced by an app's `verify.sh`; see [`verify-lib.md`](verify-lib.md). |

Each prints its options with `--help` (except verify-lib.sh, which is sourced, not run). The worktree scripts are described in
[`worktree-scripts.md`](worktree-scripts.md).

## The layout every app follows

| App path | What it is |
|---|---|
| `scripts/dev/paparazzi-diff.sh` | entry point for `sage/scripts/paparazzi-diff.sh` |
| `scripts/dev/worktree-add.sh` | entry point for `sage/scripts/worktree-add.sh` |
| `scripts/dev/worktree-rm.sh` | entry point for `sage/scripts/worktree-rm.sh` |
| `scripts/dev/check-worktree-hygiene.sh` | entry point for `sage/scripts/check-worktree-hygiene.sh` |
| `scripts/dev/incremental-build-impact.sh` | entry point for `sage/scripts/incremental-build-impact.sh` |
| `scripts/ci/verify.sh` | the app's verify script (its task table over `sage/scripts/verify-lib.sh`) |
| `scripts/benchmark/device-<axis>.sh` | the device benchmark wrappers. The device farm runs this exact path, so it must not move. |
| `.sage/scripts.conf` | optional: the app's defaults for the scripts above (below) |

An app adds only the entry points it uses. Its own scripts live next to these in `scripts/dev/` and
`scripts/ci/`.

### Each entry point is a copy of one file

Every `scripts/dev/<name>.sh` is a byte-for-byte copy of
[`templates/dev-entry-point.sh`](templates/dev-entry-point.sh), kept executable:

```sh
#!/bin/sh
# SAGE developer-script entry point. Byte-identical in every scripts/dev/<name>.sh: runs sage/scripts/<name>.sh. See sage/scripts/README.md.
s="$(dirname "$0")/../../sage/scripts/$(basename "$0")"; [ -f "$s" ] || { echo "error: sage/scripts/$(basename "$0") is missing: the SAGE submodule is not initialised, or is too old to have it." >&2; echo "       run: git submodule update --init sage" >&2; exit 2; }; exec bash "$s" "$@"
```

It runs the SAGE script of its own file name, passing every argument, so adding an entry point is
`cp sage/scripts/templates/dev-entry-point.sh scripts/dev/<name>.sh`. It holds no app parameters (those
are in `.sage/scripts.conf`), so the copies cannot drift, and when SAGE is missing it says so in two
lines:

```
error: sage/scripts/worktree-add.sh is missing: the SAGE submodule is not initialised, or is too old to have it.
       run: git submodule update --init sage
```

**Why a copy and not a symlink.** A symlink to `../../sage/scripts/<name>.sh` works too: every script
follows links to find its own directory, and the tests run each one through a link. But a link
points into the submodule, so in a fresh clone or a worktree made with plain `git worktree add`,
where `sage/` is empty, the link dangles and the user sees only the shell's error for a file that
`ls` shows is there:

```
zsh: no such file or directory: scripts/dev/worktree-add.sh
bash: scripts/dev/worktree-add.sh: No such file or directory
```

That is the most common way to meet these scripts broken, so the entry point is a real file that can
say what is wrong. It also survives a checkout with `core.symlinks=false`.

## How a script finds the app

A script works on the app checkout it serves, whichever way it is started (`scripts/dev/<name>.sh`, a
symlink, or `sage/scripts/<name>.sh` directly):

1. the checkout that contains the current directory, from any subdirectory of it;
2. but when that is the script's own SAGE checkout and SAGE is a submodule there (the script was run
   from inside the app's `sage/`), or the current directory is in no checkout at all: the superproject
   of the script's SAGE checkout, that is the app.

So in SAGE's own checkout the scripts work on SAGE, in an app on the app, and in a linked worktree of
an app on that worktree, not on the main checkout. A path given with `--repo` or as an argument still
wins. `scripts/lib/app.sh` holds this logic.

## `.sage/scripts.conf`: the app's defaults

An optional file at the app's root, committed, so every worktree has it:

```sh
# Defaults for SAGE's developer scripts (sage/scripts/README.md).
WORKTREE_BRANCH_PREFIX=ticket/
WORKTREE_SUBMODULES=sage
HYGIENE_CHECKS=stash,stray
HYGIENE_STRAY=.scratch
HYGIENE_ALL=1
```

| Key | Used by | Means | Default |
|---|---|---|---|
| `WORKTREE_BRANCH_PREFIX` | worktree-add | prefix of the default branch name | `worktree/` |
| `WORKTREE_SUBMODULES` | worktree-add, check-worktree-hygiene | space-separated submodules to populate and to check | every submodule |
| `HYGIENE_CHECKS` | check-worktree-hygiene | comma-separated subset of `stash,clean,submodule,stray` | all of them |
| `HYGIENE_STRAY` | check-worktree-hygiene | space-separated directory names that must not exist in a linked worktree | none |
| `HYGIENE_ALL` | check-worktree-hygiene | `1`: check every worktree when no directory is given | `0` |

Explicit options always win, and a repeatable option replaces the configured list rather than
adding to it: `--branch-prefix`, `--submodule`, `--checks`, `--stray`, `--all`. A directory given to
check-worktree-hygiene (as an argument or `--worktree <dir>`) narrows `HYGIENE_ALL` to that one
worktree. A non-empty `WORKTREE_BRANCH_PREFIX` in the environment wins over the file.

The file is read, not sourced: `KEY=value` lines, a value optionally in `'...'` or `"..."`, blank
lines and `#` comments. A `#` preceded by whitespace and outside quotes starts a comment, so
`HYGIENE_ALL=1 # x` means on, not off, and `"x # y" # comment` keeps the inner `#`. Nothing is
expanded or run. An unknown key is a warning (it is usually a typo); a line that is not `KEY=value`
stops the script with exit 2 and the line number. The file is read from the checkout being worked on,
so a branch can change it.

## Adopting this in an app

1. Replace each wrapper in `scripts/dev/` for the five scripts above with a copy of
   `sage/scripts/templates/dev-entry-point.sh` under the same name (`chmod +x`). Move one that lives
   elsewhere to `scripts/dev/`.
2. Move the parameters the old wrappers passed into `.sage/scripts.conf`, and commit it.
3. Callers that passed those parameters explicitly keep working: every option the scripts took
   before still works, and wins over the file.
4. Keep `scripts/ci/verify.sh` and `scripts/benchmark/device-<axis>.sh` where they are.
   An app with a root `verify.sh` moves it to `scripts/ci/verify.sh`.

## Tests

`/bin/bash scripts/tests/app-entry-points-test.sh` builds a scratch app with SAGE as a real submodule
and runs every entry point through the template and through a symlink, from a subdirectory, from
inside `sage/`, from outside any checkout and from SAGE's own checkout; it checks the config defaults
and that options win over them, and the message for a submodule that is not initialised.
`/bin/bash scripts/tests/worktree-scripts-test.sh` covers the worktree scripts themselves.

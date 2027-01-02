# SAGE's scripts for apps

An app that includes SAGE as the submodule `sage` gets its developer scripts from here. Every app
exposes them at the same paths, keeps its own defaults in one config file, and carries no hand-written
wrapper around them.

## The app-facing scripts

| Script | What it does |
|---|---|
| `check-daemon-args.sh [--sage <dir>] [<root>]` | Fails when the app's daemon JVM args drift from SAGE's `gradle.properties`, or when a tracked build/CI file passes one on the command line. See [Daemon JVM args](../docs/consuming-sage.md#daemon-jvm-args). |
| `check-desktop-image.sh --out <dir> [--baseline <app image>] [--input <steps>] […] <app image>` | Starts a built desktop app on a private virtual display and fails when it shows no window, logs a linkage error, has classes that no longer link or looks different from the unshrunk app. See [Checking a shrunk desktop app](../docs/releasing.md#checking-a-shrunk-desktop-app). |
| `check-r8-keepnames.sh --package <prefix> <mapping.txt[.gz]>…` | Fails when R8 renamed a class under the app's package prefix in its release mapping. See [Release class names](check-r8-keepnames.md). |
| `check-user-facing-strings.sh` | Fails when a user-facing SAGE event is given a string literal. |
| `gen-download-page.sh [--check]` | Prints an app's `docs/download.md` from its GitHub releases: the Stable and Nightly tabs, each platform's links built from the release's real asset names, and the Google Play block when the app sets an applicationId. An app's entry point at `scripts/ci/gen-download-page.sh` runs this; settings are in `.sage/download-page.conf`. See [Releasing](../docs/releasing.md#pages). |
| `paparazzi-diff.sh [--repo <dir>] [--keep] [--no-record] [--top N] [--changes <dir>] [task]` | Re-renders the Paparazzi goldens, ranks the screenshots that changed by how many pixels differ, writes `golden \| diff \| new` montages to `build/paparazzi-review/`, and restores the goldens. With `--changes <dir>` it also writes untouched before/after images and `manifest.json`, defaulting to `cleanRecordPaparazziDebug`. See [paparazzi-diff.md](paparazzi-diff.md) and [Presenting screenshots for review](../docs/ui-guidelines.md#presenting-screenshots-for-review). |
| `worktree-add.sh <name> [base-ref]` | A build-ready linked worktree: copies `local.properties`, and populates each submodule as a reference clone of the main checkout's. |
| `worktree-rm.sh [--force] <path>...` | Removes linked worktrees, including ones that contain a submodule, after checking that no work would be lost. |
| `check-worktree-hygiene.sh [dir]` | Pre-merge checks: the shared stash, a dirty tree, the submodule pins, stray directories in linked worktrees. |
| `release/cut-release.sh [--remote <name>] [--source <ref>] [--push] [--adopt-existing-release] <X.Y.Z>` | Cuts one release: a commit on `release` whose tree is the source tree, with a `Source-Commit` trailer, and a strict `X.Y.Z` tag on that commit. See [Releasing](../docs/releasing.md). |
| `incremental-build-impact.sh [--repo <dir>] [--app …] [--task …] […]` | For each module an app compiles, how many compile tasks one ABI change to it re-runs. |
| `build-timing.sh [--repo <dir>] [--discard <N>] [--record <N>] [--app-file <path>] [--sage-file <path>] <task>...` | Times full, configuration and optional incremental builds, then prints one `BUILD_TIMING` JSON line. See [`build-timing.md`](build-timing.md). |
| `nightly.sh` | The shared nightly for an app hosted outside GitHub: runs the Gate, builds the Installables and uploads the Nightly. An app's entry point at `scripts/nightly.sh` runs this; settings are in `.sage/nightly.conf`. See [Releasing](../docs/releasing.md#nightlies-for-apps-hosted-outside-github). |
| `oneoff.sh [--gate] <commit>` | Builds a commit of an app hosted outside GitHub in a temporary detached worktree and uploads it as a One-off Build. For an app with `APK` in `NIGHTLY_INSTALLABLES`, the commit must already set `abiApks = true`. An app's entry point at `scripts/oneoff.sh` runs this; it reuses `.sage/nightly.conf` (no new keys). See [Releasing](../docs/releasing.md#one-off-builds). |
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
| `scripts/dev/build-timing.sh` | entry point for `sage/scripts/build-timing.sh` |
| `scripts/ci/verify.sh` | the app's verify script (its task table over `sage/scripts/verify-lib.sh`) |
| `scripts/ci/gen-download-page.sh` | entry point for `sage/scripts/gen-download-page.sh` (a copy of `scripts/templates/dev-entry-point.sh`; for an app site's Pages workflow) |
| `scripts/nightly.sh` | entry point for `sage/scripts/nightly.sh` (for an app hosted outside GitHub) |
| `scripts/oneoff.sh` | entry point for `sage/scripts/oneoff.sh` (one-off builds; an app hosted outside GitHub) |
| `scripts/benchmark/device-<axis>.sh` | the device benchmark wrappers. The device farm runs this exact path, so it must not move. |
| `.sage/scripts.conf` | optional: the app's defaults for the scripts above (below) |
| `.sage/nightly.conf` | the app's nightly settings (required to run nightlies; below) |
| `.sage/download-page.conf` | the app's download page settings (required to generate the site's download page; below) |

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

The download page's entry point, `scripts/ci/gen-download-page.sh`, is another copy of
[`templates/dev-entry-point.sh`](templates/dev-entry-point.sh): it sits at the same depth as
`scripts/dev/`, so the template reaches `sage/scripts/gen-download-page.sh` unchanged. An app adds it
with `cp sage/scripts/templates/dev-entry-point.sh scripts/ci/gen-download-page.sh && chmod +x
scripts/ci/gen-download-page.sh`.

The nightly entry point, `scripts/nightly.sh`, is a copy of
[`templates/nightly-entry-point.sh`](templates/nightly-entry-point.sh) in the same way. It sits one
directory below `scripts/`, so it reaches `sage/` through `../sage/scripts/`:

```sh
#!/bin/sh
# SAGE nightly entry point. Byte-identical in every scripts/nightly.sh: runs sage/scripts/nightly.sh. See sage/scripts/README.md.
s="$(dirname "$0")/../sage/scripts/$(basename "$0")"; [ -f "$s" ] || { echo "error: sage/scripts/$(basename "$0") is missing: the SAGE submodule is not initialised, or is too old to have it." >&2; echo "       run: git submodule update --init sage" >&2; exit 2; }; exec bash "$s" "$@"
```

An app that runs nightlies adds it with
`cp sage/scripts/templates/nightly-entry-point.sh scripts/nightly.sh && chmod +x scripts/nightly.sh`,
and never puts settings in it: they belong in `.sage/nightly.conf`.

The one-off entry point, `scripts/oneoff.sh`, is a byte-for-byte copy of
[`templates/oneoff-entry-point.sh`](templates/oneoff-entry-point.sh) in the same way, and runs
`sage/scripts/oneoff.sh`:

```sh
#!/bin/sh
# SAGE one-off build entry point. Byte-identical in every scripts/oneoff.sh: runs sage/scripts/oneoff.sh. See sage/scripts/README.md.
s="$(dirname "$0")/../sage/scripts/$(basename "$0")"; [ -f "$s" ] || { echo "error: sage/scripts/$(basename "$0") is missing: the SAGE submodule is not initialised, or is too old to have it." >&2; echo "       run: git submodule update --init sage" >&2; exit 2; }; exec bash "$s" "$@"
```

An app adds it with
`cp sage/scripts/templates/oneoff-entry-point.sh scripts/oneoff.sh && chmod +x scripts/oneoff.sh`.
It reuses `.sage/nightly.conf`; there are no one-off keys.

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

## Timing builds

`scripts/dev/build-timing.sh <gradle task>...` (or `sage/scripts/build-timing.sh`) times a Gradle
build. It runs one untimed online build, then `--discard` + `--record` timed passes for `full`,
`configuration`, and the incremental timings given with `--app-file` and `--sage-file`. It prints one
`BUILD_TIMING {json}` line. Options, what each pass does, recommended sage-sample files and every
JSON field are in [`build-timing.md`](build-timing.md).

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

## `.sage/nightly.conf`: the app's nightly settings

An app hosted outside GitHub keeps its nightly settings in `.sage/nightly.conf` at its root,
committed, so every worktree has it (it is required to run nightlies):

```sh
# Nightly settings for this app (sage/scripts/README.md).
NIGHTLY_APP=example-app
NIGHTLY_HOST=https://apps.example.org
NIGHTLY_TOKEN=...
NIGHTLY_INSTALLABLES=APK,RPM
NIGHTLY_APK_TASK=:apps:android:collectReleaseApks
NIGHTLY_RPM_TASK=:apps:jvm:packageRpm
NIGHTLY_GATE=scripts/ci/verify.sh
# NIGHTLY_TELEMETRY_URL=https://telemetry.example.org/v1/logs
# NIGHTLY_TELEMETRY_TOKEN=...
```

| Key | Required | Means | Default |
|---|---|---|---|
| `NIGHTLY_APP` | yes | Hosted App name in the host's URLs, matching `[a-z0-9-]+` | none |
| `NIGHTLY_HOST` | yes | Host base URL starting `http://` or `https://`; trailing `/`s are stripped | none |
| `NIGHTLY_TOKEN` | yes | Bearer token for the host's write routes; never printed or put in a process argument | none |
| `NIGHTLY_INSTALLABLES` | yes | Comma-separated list of `APK` and `RPM`; built and uploaded in that order | none |
| `NIGHTLY_APK_TASK` | when `APK` is listed | Gradle task that builds the release APK set. It must produce exactly two APKs directly under `<module>/build/outputs/release-apks/`, one ending `-arm64-v8a.apk` and one ending `-x86_64.apk`, with no universal APK (set `abiApks = true` in `sageAndroidApp`): the plain release variant, with no flavour subdirectory such as `<variant>/`. Uploaded as the parts `apk-arm64-v8a` then `apk-x86_64`. | none |
| `NIGHTLY_RPM_TASK` | when `RPM` is listed | Compose's Gradle task that builds the RPM: `packageRpm`, or `packageReleaseRpm` for a shrunk one. The script looks in that task's own folder | none |
| `NIGHTLY_GATE` | no | Gate script relative to the app root | `scripts/ci/verify.sh` |
| `NIGHTLY_TELEMETRY_URL` | no, with `NIGHTLY_TELEMETRY_TOKEN` | Full `http://` or `https://` Telemetry URL passed to the Installable builds as `SAGE_TELEMETRY_BUILD_URL`, exactly as written | none |
| `NIGHTLY_TELEMETRY_TOKEN` | no, with `NIGHTLY_TELEMETRY_URL` | Write token passed to the Installable builds as `SAGE_TELEMETRY_BUILD_TOKEN`, never printed or put in a process argument | none |

The file is read, not sourced, with the same syntax as `.sage/scripts.conf`: `KEY=value` lines, a
value optionally in `'...'` or `"..."`, blank lines and `#` comments (a `#` preceded by whitespace
and outside quotes starts a comment). Nothing is expanded or run. Unlike `.sage/scripts.conf`, an
unknown key is an error: a missing required key, an unknown key, a bad `NIGHTLY_INSTALLABLES`
entry, a malformed line (with its line number), a bad `NIGHTLY_APP`/`NIGHTLY_HOST` shape, a
`NIGHTLY_TOKEN` containing a backslash, double quote or whitespace, or a Telemetry pair that is
only half set, a URL that is not a full `http://`/`https://` URL without whitespace, quotes or
backslash, or a token with those characters stops the script with exit 2, naming the file and key
but never the value, before anything runs or is posted. The Telemetry URL and token are passed
only to the Installable builds, never to the Gate; without both keys the builds run with the
Telemetry build variables unset whatever the caller's environment holds. The upload contract and
the flow are in
[Releasing](../docs/releasing.md#nightlies-for-apps-hosted-outside-github).

One-off builds (`scripts/oneoff.sh`) reuse this same `.sage/nightly.conf`, read from the caller's
app checkout, with no new keys; see [Releasing](../docs/releasing.md#one-off-builds). It accepts
`NIGHTLY_TELEMETRY_URL` and `NIGHTLY_TELEMETRY_TOKEN`, but its Gate and builds always run with both
Telemetry build variables unset, so a One-off Build never reports Telemetry.

## `.sage/download-page.conf`: the app's download page settings

An app whose site has a download page keeps its settings in `.sage/download-page.conf` at its root,
committed, so every worktree has it (it is required to generate the page with
`scripts/ci/gen-download-page.sh`):

```sh
# Download page settings for this app (sage/scripts/README.md).
DOWNLOAD_REPO=example-org/example-app
DOWNLOAD_BUILD_PAGE=build.md
DOWNLOAD_PLAY_ID=com.example.app
```

| Key | Required | Means |
|---|---|---|
| `DOWNLOAD_REPO` | yes | GitHub repository as `owner/name`. `GH_REPO` in the environment overrides it |
| `DOWNLOAD_BUILD_PAGE` | yes | The site's build-from-source page: a file name under `docs/`, such as `build.md`, which must exist there |
| `DOWNLOAD_PLAY_ID` | no | The `applicationId` on Google Play; set = the page prints the Google Play block (the Play button, beta tip and the direct-downloads paragraph) |

The file is read, not sourced, with the same syntax as `.sage/scripts.conf`: `KEY=value` lines, a
value optionally in `'...'` or `"..."`, blank lines and `#` comments (a `#` preceded by whitespace
and outside quotes starts a comment). Nothing is expanded or run. Unlike `.sage/scripts.conf`, it is
strict: a missing file, an unknown key, a malformed line (with its line number), a missing required
key, a bad value (`DOWNLOAD_REPO` not `owner/name`, `DOWNLOAD_BUILD_PAGE` not a bare file name or not
present under `docs/`, `DOWNLOAD_PLAY_ID` not an Android applicationId) stops the script with exit 2,
names the file and key on stderr and prints nothing on stdout. `--check` validates the config only,
with no `gh` and no network, and prints one OK line naming the effective repository and build page.

Without arguments the script prints the page on stdout: a Stable tab for the latest release and a
Nightly tab for the rolling `nightly` release, with each platform's links built from the release's
real asset names (a missing release is not an error — its tab says so) and a closing build-from-source
link to `DOWNLOAD_BUILD_PAGE`. `gh` must be authenticated (`GH_TOKEN`). The generated page is
`docs/download.md`, a gitignored build artifact, never committed; see
[Releasing](../docs/releasing.md#pages).

## Adopting this in an app

1. Replace each wrapper in `scripts/dev/` for the six scripts above with a copy of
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
`/bin/bash scripts/tests/nightly-test.sh` covers the nightly script and its entry point against a
throwaway app with fake gate, Gradle, `date` and `curl`: configuration syntax and strict errors,
skipping, gate/build failures, artifact discovery, upload responses, Failed Attempt handling and
the entry point's missing-submodule message.
`/bin/bash scripts/tests/gen-download-page-test.sh` covers the download page generator through the
real entry-point template in scratch apps, against a stub `gh` and fixture release JSON in
`scripts/tests/fixtures/download-page/`: with and without Google Play, both tabs and every platform's
links, per-ABI APKs present or absent or with no universal, the 32-bit link order, no desktop
installers, rpm-only, the mapping file never linked, the nightly app-bundle name, missing
stable/nightly/both, a 404 from `gh`, `--check`, each strict config error and the `GH_REPO` override.
`/bin/bash scripts/tests/oneoff-test.sh` covers the one-off build script and its entry point against
throwaway apps with a real `sage/` submodule, fake gate, Gradle, `date` and `curl`: argument and
config errors, building a commit other than HEAD with its pinned submodule in a temporary worktree,
optional Gate, artifact discovery, upload responses, cleanup, and the entry point's
missing-submodule message.
`/bin/bash scripts/tests/build-timing-test.sh` covers the build timing script with a fake Gradle wrapper:
default and custom pass counts, untimed and timed flags, odd and even medians, result fields and escaping,
configuration and incremental timings, accumulated edits and file restoration, build failures,
interruption, usage errors and app discovery.
`/bin/bash scripts/tests/verify-shell-tests-test.sh` covers the shell-test task of SAGE's own `verify.sh`
with fake test scripts and a fake Gradle wrapper: each script runs once and must report a pass count, the summary
names a failed script and its checks, and an interrupted run leaves nothing behind.
`/bin/bash scripts/tests/check-desktop-image-test.sh` covers the desktop app check with a fake launcher and a fake Xvfb:
every way an app can fail it, the baseline comparison, linking real classes, and that nothing it starts outlives it.
Where Xvfb is installed it also types into a real window.
